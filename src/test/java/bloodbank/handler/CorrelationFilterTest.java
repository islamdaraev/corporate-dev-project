package bloodbank.handler;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Фильтр номера запроса без Spring: проверяем только его собственное поведение. */
class CorrelationFilterTest {

    private final CorrelationFilter filter = new CorrelationFilter();

    @AfterEach
    void cleanMdc() {
        MDC.clear();
    }

    /** Прогоняет запрос и возвращает номер, который увидел код внутри цепочки (то есть контроллер). */
    private String run(String headerValue, MockHttpServletResponse response) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (headerValue != null) {
            request.addHeader(CorrelationId.HEADER, headerValue);
        }
        AtomicReference<String> seenInside = new AtomicReference<>();
        MockFilterChain chain = new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
                seenInside.set(CorrelationId.current());
            }
        };
        filter.doFilter(request, response, chain);
        return seenInside.get();
    }

    @Test
    void goodIdFromTheClientIsKeptInMdcAndInTheResponse() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        String seen = run("abc-123", response);

        assertEquals("abc-123", seen);
        assertEquals("abc-123", response.getHeader(CorrelationId.HEADER));
    }

    @Test
    void missingIdIsGeneratedAndReturnedToTheClient() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        String seen = run(null, response);

        assertTrue(seen.matches("[0-9a-f-]{36}"), "должен быть uuid, а было: " + seen);
        assertEquals(seen, response.getHeader(CorrelationId.HEADER));
    }

    @Test
    void strangeOrTooLongIdIsReplaced() throws Exception {
        for (String bad : new String[]{"bad id <script>", "a".repeat(65), "line\nbreak"}) {
            MockHttpServletResponse response = new MockHttpServletResponse();

            String seen = run(bad, response);

            assertNotEquals(bad, seen);
            assertTrue(seen.matches("[0-9a-f-]{36}"), "должен быть uuid, а было: " + seen);
            assertEquals(seen, response.getHeader(CorrelationId.HEADER));
        }
    }

    @Test
    void errorDispatchGetsTheSameIdAsTheFirstPass() throws Exception {
        // запрос отклонён до контроллера, Tomcat переадресует ответ на /error: второй проход фильтра
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse firstResponse = new MockHttpServletResponse();
        filter.doFilter(request, firstResponse, new MockFilterChain());
        String firstId = firstResponse.getHeader(CorrelationId.HEADER);

        request.setDispatcherType(jakarta.servlet.DispatcherType.ERROR);
        AtomicReference<String> seenOnError = new AtomicReference<>();
        MockFilterChain errorChain = new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
                seenOnError.set(CorrelationId.current());
            }
        };
        MockHttpServletResponse errorResponse = new MockHttpServletResponse();
        filter.doFilter(request, errorResponse, errorChain);

        assertEquals(firstId, seenOnError.get());
        assertEquals(firstId, errorResponse.getHeader(CorrelationId.HEADER));
    }

    @Test
    void mdcIsClearedAfterTheRequest() throws Exception {
        run("abc-123", new MockHttpServletResponse());

        assertEquals(CorrelationId.MISSING, CorrelationId.current());
    }

    @Test
    void mdcIsClearedEvenWhenTheRequestFails() {
        MockFilterChain failing = new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res)
                    throws IOException, ServletException {
                throw new ServletException("boom");
            }
        };
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(CorrelationId.HEADER, "abc-123");

        assertThrows(ServletException.class,
                () -> filter.doFilter(request, new MockHttpServletResponse(), failing));

        assertEquals(CorrelationId.MISSING, CorrelationId.current());
    }
}
