package bloodbank.config;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Настоящая цепочка фильтров: номер запроса есть и у ответов, которые рождаются в Spring Security
 * (401 и 403), и у ошибок контроллера. Во всех случаях номер в теле равен номеру в заголовке.
 */
class CorrelationFlowTest extends ApiTestSupport {

    private void assertBodyAndHeaderAgree(MvcResult result, String expectedId) throws Exception {
        String inHeader = result.getResponse().getHeader("X-Correlation-Id");
        String inBody = body(result).get("correlationId").asText();
        assertEquals(inHeader, inBody);
        if (expectedId != null) {
            assertEquals(expectedId, inBody);
        }
    }

    @Test
    void answer401CarriesTheClientsId() throws Exception {
        MvcResult result = mvc.perform(get(UNITS).header("X-Correlation-Id", "from-client-1")).andReturn();

        assertEquals(401, result.getResponse().getStatus());
        assertBodyAndHeaderAgree(result, "from-client-1");
    }

    @Test
    void answer403CarriesTheClientsId() throws Exception {
        Account plain = user("plain-user");

        MvcResult result = mvc.perform(get(UNITS).header("Authorization", plain.bearer())
                .header("X-Correlation-Id", "from-client-2")).andReturn();

        assertEquals(403, result.getResponse().getStatus());
        assertBodyAndHeaderAgree(result, "from-client-2");
    }

    @Test
    void controllerErrorCarriesTheClientsId() throws Exception {
        Account tech = technician("tech-1");

        MvcResult result = mvc.perform(get(UNITS + "/not-a-uuid").header("Authorization", tech.bearer())
                .header("X-Correlation-Id", "from-client-3")).andReturn();

        assertEquals(400, result.getResponse().getStatus());
        assertBodyAndHeaderAgree(result, "from-client-3");
    }

    @Test
    void successfulAnswerAlsoReturnsTheHeader() throws Exception {
        MvcResult result = mvc.perform(get("/actuator/health").header("X-Correlation-Id", "from-client-4"))
                .andReturn();

        assertEquals(200, result.getResponse().getStatus());
        assertEquals("from-client-4", result.getResponse().getHeader("X-Correlation-Id"));
    }

    @Test
    void withoutTheHeaderTheServiceMintsOneForA401() throws Exception {
        MvcResult result = mvc.perform(get(UNITS)).andReturn();

        assertEquals(401, result.getResponse().getStatus());
        assertBodyAndHeaderAgree(result, null);
    }
}
