package bloodbank.client;

import bloodbank.config.DownstreamProperties;
import bloodbank.domain.DownstreamRejected;
import bloodbank.domain.DownstreamUnavailable;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Настоящий клиент против настоящего HTTP-сервера на свободном порту (без моков RestClient).
 * Больница здесь это маленький сервер, у которого мы сами выбираем ответ.
 * Таймаут в этих тестах 200 мс (чтобы тест был быстрым), в dev-настройках он 2 с.
 */
class HttpHospitalNotifierTest {

    /** Что сервер получил: нужно проверить метод, путь, заголовки и тело. */
    record Received(String method, String path, String contentType, String correlationId, String body) {
    }

    private HttpServer server;
    private final CopyOnWriteArrayList<Received> received = new CopyOnWriteArrayList<>();
    private volatile int answerStatus = 200;
    private volatile long answerDelayMs = 0;

    @BeforeEach
    void startHospital() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            received.add(new Received(
                    exchange.getRequestMethod(),
                    exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("Content-Type"),
                    exchange.getRequestHeaders().getFirst("X-Correlation-Id"),
                    body));
            try {
                Thread.sleep(answerDelayMs);
            } catch (InterruptedException ignored) {
                // тест закончился раньше, чем сервер ответил
            }
            try {
                exchange.sendResponseHeaders(answerStatus, -1);
            } catch (IOException ignored) {
                // клиент уже ушёл по таймауту: так и задумано
            }
            exchange.close();
        });
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();
    }

    @AfterEach
    void stopHospital() {
        MDC.clear();
        server.stop(0);
        ((java.util.concurrent.ExecutorService) server.getExecutor()).shutdownNow();
    }

    private HttpHospitalNotifier notifierFor(int port, Duration timeout) {
        DownstreamProperties props = new DownstreamProperties("http://127.0.0.1:" + port, timeout);
        RestClient client = DownstreamClient.restClient(RestClient.builder(), props);
        return new HttpHospitalNotifier(client);
    }

    private HttpHospitalNotifier notifier() {
        return notifierFor(server.getAddress().getPort(), Duration.ofMillis(200));
    }

    // ---------- что уходит больнице ----------

    @Test
    void successfulCallPostsTheBusinessKeyAsJson() {
        notifier().notifyIssued("BU-2026-000001");

        assertEquals(1, received.size());
        Received r = received.get(0);
        assertEquals("POST", r.method());
        assertEquals("/notifications", r.path());
        assertTrue(r.contentType().startsWith("application/json"), r.contentType());
        assertEquals("{\"businessKey\":\"BU-2026-000001\"}", r.body());
    }

    @Test
    void correlationIdFromMdcGoesToTheHospitalAsAHeader() {
        MDC.put("correlationId", "req-42");

        notifier().notifyIssued("BU-2026-000001");

        assertEquals("req-42", received.get(0).correlationId());
    }

    @Test
    void withoutCorrelationIdNoHeaderIsSent() {
        notifier().notifyIssued("BU-2026-000001");

        assertNull(received.get(0).correlationId());
    }

    // ---------- "больнице сейчас плохо": DownstreamUnavailable ----------

    @Test
    void status500IsUnavailableAndPostWasSentOnlyOnce() {
        answerStatus = 500;

        assertThrows(DownstreamUnavailable.class, () -> notifier().notifyIssued("BU-2026-000001"));

        assertEquals(1, received.size(), "POST не должен повторяться");
    }

    @Test
    void status503IsUnavailable() {
        answerStatus = 503;

        assertThrows(DownstreamUnavailable.class, () -> notifier().notifyIssued("BU-2026-000001"));
    }

    @Test
    void status429IsUnavailableNotRejected() {
        answerStatus = 429;

        assertThrows(DownstreamUnavailable.class, () -> notifier().notifyIssued("BU-2026-000001"));
        assertEquals(1, received.size());
    }

    @Test
    void slowHospitalGivesUnavailableAfterTheTimeoutNotAfterTheAnswer() {
        answerDelayMs = 3000;
        long start = System.nanoTime();

        assertThrows(DownstreamUnavailable.class, () -> notifier().notifyIssued("BU-2026-000001"));

        long tookMs = (System.nanoTime() - start) / 1_000_000;
        assertTrue(tookMs < 2000, "ждали слишком долго: " + tookMs + " мс");
        assertEquals(1, received.size(), "POST не должен повторяться после таймаута");
    }

    @Test
    void connectionRefusedIsUnavailable() throws IOException {
        // порт, на котором точно никто не слушает: открыли и закрыли
        int closedPort;
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
            closedPort = socket.getLocalPort();
        }

        assertThrows(DownstreamUnavailable.class,
                () -> notifierFor(closedPort, Duration.ofMillis(200)).notifyIssued("BU-2026-000001"));
    }

    // ---------- "больница не приняла": DownstreamRejected ----------

    @Test
    void status400IsRejectedWithItsCode() {
        answerStatus = 400;

        DownstreamRejected ex = assertThrows(DownstreamRejected.class,
                () -> notifier().notifyIssued("BU-2026-000001"));

        assertTrue(ex.getMessage().contains("400"), ex.getMessage());
        assertEquals(1, received.size());
    }

    @Test
    void status404And422AreRejected() {
        for (int status : new int[]{404, 422}) {
            answerStatus = status;

            DownstreamRejected ex = assertThrows(DownstreamRejected.class,
                    () -> notifier().notifyIssued("BU-2026-000001"));

            assertTrue(ex.getMessage().contains(String.valueOf(status)), ex.getMessage());
        }
    }

    @Test
    void any2xxIsSuccess() {
        for (int status : new int[]{200, 201, 202, 204}) {
            answerStatus = status;
            notifier().notifyIssued("BU-2026-000001");
        }
        assertEquals(4, received.size());
    }
}
