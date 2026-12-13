package bloodbank.config;

import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Защитные заголовки есть и на странице, и на ответе API с отказом. */
class SecurityHeadersTest extends ApiTestSupport {

    private static final String CSP = "default-src 'self'; script-src 'self'; style-src 'self'; "
            + "img-src 'self' data:; base-uri 'self'; form-action 'self'; frame-ancestors 'none'";

    @Test
    void thePageComesWithProtectiveHeaders() throws Exception {
        mvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", CSP))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                // эти два Spring ставит сам, проверяем, что мы их не потеряли
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"));
    }

    @Test
    void aRefusedApiRequestHasThemToo() throws Exception {
        mvc.perform(get(UNITS + "/1/history"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Content-Security-Policy", CSP))
                .andExpect(header().string("Referrer-Policy", "no-referrer"));
    }
}
