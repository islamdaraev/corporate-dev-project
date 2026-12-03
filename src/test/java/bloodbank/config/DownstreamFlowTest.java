package bloodbank.config;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Сквозная проверка выдачи пакета: настоящая база, настоящие токены и настоящий HTTP-сервер вместо больницы.
 * Главное правило лабы: пакет выдан и записан в базе, что бы ни ответила больница.
 */
class DownstreamFlowTest extends ApiTestSupport {

    /** Свободный порт выбираем один раз: адрес больницы входит в настройки и не меняется между тестами. */
    private static final int HOSPITAL_PORT = freePort();

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @DynamicPropertySource
    static void hospitalSettings(DynamicPropertyRegistry registry) {
        registry.add("app.downstream.base-url", () -> "http://127.0.0.1:" + HOSPITAL_PORT);
        // в тесте короткий таймаут, чтобы не ждать; в dev-настройках он 2 секунды
        registry.add("app.downstream.timeout", () -> "300ms");
    }

    /** Что больница получила: путь, заголовок с номером запроса и тело. */
    record Call(String method, String path, String correlationId, String body) {
    }

    private HttpServer hospital;
    private ExecutorService hospitalThreads;
    private final List<Call> calls = new CopyOnWriteArrayList<>();
    private volatile int answerStatus;
    private volatile long answerDelayMs;

    private ListAppender<ILoggingEvent> logs;
    private Logger serviceLogger;

    @BeforeEach
    void startHospitalAndLogCapture() throws IOException {
        answerStatus = 200;
        answerDelayMs = 0;
        calls.clear();

        hospital = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), HOSPITAL_PORT), 0);
        hospital.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            calls.add(new Call(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("X-Correlation-Id"), body));
            try {
                Thread.sleep(answerDelayMs);
                exchange.sendResponseHeaders(answerStatus, -1);
            } catch (InterruptedException | IOException ignored) {
                // клиент ушёл по таймауту или тест закончился
            }
            exchange.close();
        });
        hospitalThreads = Executors.newFixedThreadPool(4);
        hospital.setExecutor(hospitalThreads);
        hospital.start();

        serviceLogger = (Logger) LoggerFactory.getLogger(BloodUnitService.class);
        logs = new ListAppender<>();
        logs.start();
        serviceLogger.addAppender(logs);
    }

    @AfterEach
    void stopHospital() {
        serviceLogger.detachAppender(logs);
        hospital.stop(0);
        hospitalThreads.shutdownNow();
    }

    /** Пакет дошёл до RELEASED, получатель назначен: можно выдавать. */
    private String readyToIssue(Account boss, String number) throws Exception {
        user("aidar");
        String id = createUnit(boss, number);
        assertEquals(200, move(boss, id, "test"));
        assertEquals(200, move(boss, id, "release"));
        assertEquals(200, assign(boss, id, "aidar"));
        return id;
    }

    private void assertIssuedAndSaved(String id) {
        assertEquals("ISSUED", statusInTable(id));
        assertEquals(4, historyRows(id)); // COLLECTED, TESTED, RELEASED, ISSUED
    }

    // ---------- больница отвечает ----------

    @Test
    void hospitalGetsOnePostWithTheBusinessKeyAndTheSameCorrelationId() throws Exception {
        Account boss = chief("boss");
        String id = readyToIssue(boss, "BU-2026-000901");

        send(post(UNITS + "/" + id + "/issue").header("X-Correlation-Id", "req-901"), boss)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"));

        assertIssuedAndSaved(id);
        assertEquals(1, calls.size());
        Call call = calls.get(0);
        assertEquals("POST", call.method());
        assertEquals("/notifications", call.path());
        assertEquals("{\"businessKey\":\"BU-2026-000901\"}", call.body());
        assertEquals("req-901", call.correlationId());
    }

    // ---------- больница не может ответить: выдача всё равно состоялась ----------

    @Test
    void hospitalAnswers500ButTheUnitStaysIssuedAndTheClientGets200() throws Exception {
        answerStatus = 500;
        Account boss = chief("boss");
        String id = readyToIssue(boss, "BU-2026-000902");

        send(post(UNITS + "/" + id + "/issue"), boss)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"));

        assertIssuedAndSaved(id);
        assertEquals(1, calls.size(), "POST не повторяется");
    }

    @Test
    void hospitalAnswers422ButTheUnitStaysIssued() throws Exception {
        answerStatus = 422;
        Account boss = chief("boss");
        String id = readyToIssue(boss, "BU-2026-000903");

        send(post(UNITS + "/" + id + "/issue"), boss).andExpect(status().isOk());

        assertIssuedAndSaved(id);
    }

    @Test
    void hospitalAnswers429ButTheUnitStaysIssued() throws Exception {
        answerStatus = 429;
        Account boss = chief("boss");
        String id = readyToIssue(boss, "BU-2026-000904");

        send(post(UNITS + "/" + id + "/issue"), boss).andExpect(status().isOk());

        assertIssuedAndSaved(id);
    }

    @Test
    void hospitalIsTooSlowButTheUnitStaysIssuedAndTheClientDoesNotWaitForIt() throws Exception {
        answerDelayMs = 4000;
        Account boss = chief("boss");
        String id = readyToIssue(boss, "BU-2026-000905");

        long start = System.nanoTime();
        send(post(UNITS + "/" + id + "/issue"), boss).andExpect(status().isOk());
        long tookMs = (System.nanoTime() - start) / 1_000_000;

        assertIssuedAndSaved(id);
        assertTrue(tookMs < 3000, "ответ клиенту ждал больницу слишком долго: " + tookMs + " мс");
        assertEquals(1, calls.size(), "POST не повторяется после таймаута");
    }

    @Test
    void hospitalIsNotListeningButTheUnitStaysIssued() throws Exception {
        hospital.stop(0); // порт закрыт: соединение будет отвергнуто
        Account boss = chief("boss");
        String id = readyToIssue(boss, "BU-2026-000906");

        send(post(UNITS + "/" + id + "/issue"), boss)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"));

        assertIssuedAndSaved(id);
    }

    // ---------- журнал ----------

    @Test
    void failureIsLoggedAsAWarningWithTheRequestsCorrelationId() throws Exception {
        answerStatus = 503;
        Account boss = chief("boss");
        String id = readyToIssue(boss, "BU-2026-000907");

        send(post(UNITS + "/" + id + "/issue").header("X-Correlation-Id", "req-907"), boss)
                .andExpect(status().isOk());

        ILoggingEvent warning = logs.list.stream()
                .filter(e -> e.getLevel() == Level.WARN)
                .findFirst().orElseThrow(() -> new AssertionError("в логе нет предупреждения"));
        assertTrue(warning.getFormattedMessage().contains("BU-2026-000907"), warning.getFormattedMessage());
        assertEquals("req-907", warning.getMDCPropertyMap().get("correlationId"));
    }

    // ---------- больницу не трогаем, если выдачи не было ----------

    @Test
    void repeatedIssueIs409AndTheHospitalIsNotCalledAgain() throws Exception {
        Account boss = chief("boss");
        String id = readyToIssue(boss, "BU-2026-000908");
        send(post(UNITS + "/" + id + "/issue"), boss).andExpect(status().isOk());
        calls.clear();

        send(post(UNITS + "/" + id + "/issue"), boss)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));

        assertEquals(0, calls.size());
        assertIssuedAndSaved(id);
    }

    @Test
    void issueWithoutRecipientIs409AndTheHospitalIsNotCalled() throws Exception {
        Account boss = chief("boss");
        String id = createUnit(boss, "BU-2026-000909");
        assertEquals(200, move(boss, id, "test"));
        assertEquals(200, move(boss, id, "release"));

        send(post(UNITS + "/" + id + "/issue"), boss)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_RECIPIENT"));

        assertEquals("RELEASED", statusInTable(id));
        assertEquals(0, calls.size());
    }

    @Test
    void technicianCannotIssueAndTheHospitalIsNotCalled() throws Exception {
        Account boss = chief("boss");
        Account lab = technician("lab1");
        String id = readyToIssue(boss, "BU-2026-000910");

        send(post(UNITS + "/" + id + "/issue"), lab).andExpect(status().isForbidden());

        assertEquals("RELEASED", statusInTable(id));
        assertEquals(0, calls.size());
    }
}
