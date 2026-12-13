package bloodbank.config;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Защита от перебора по-настоящему, через HTTP, с рабочими пределами (5 и 5). */
@TestPropertySource(properties = {"app.limits.login-max-failures=5", "app.limits.register-max-requests=5"})
class LoginLimitFlowTest extends ApiTestSupport {

    // у каждого теста свой адрес: счётчики живут, пока жив контекст приложения
    private static MockHttpServletRequestBuilder from(String address, MockHttpServletRequestBuilder request) {
        return request.with(servletRequest -> {
            servletRequest.setRemoteAddr(address);
            return servletRequest;
        });
    }

    private MvcResult loginFrom(String address, String name, String password) throws Exception {
        return mvc.perform(from(address, post("/api/v1/auth/login"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json("username", name, "password", password))).andReturn();
    }

    @Test
    void afterFiveWrongPasswordsEvenTheRightOneIsRefused() throws Exception {
        String password = randomPassword();
        userService.register("aidar", password);
        for (int i = 0; i < 5; i++) {
            assertEquals(401, loginFrom("10.1.0.1", "aidar", randomPassword()).getResponse().getStatus());
        }

        MvcResult sixth = loginFrom("10.1.0.1", "aidar", password);

        assertEquals(429, sixth.getResponse().getStatus());
        assertEquals("TOO_MANY_ATTEMPTS", body(sixth).get("code").asText());
        assertNotNull(sixth.getResponse().getHeader("Retry-After"));
        // владелец с другого адреса не заперт
        assertEquals(200, loginFrom("10.1.0.2", "aidar", password).getResponse().getStatus());
    }

    @Test
    void theSixthRegistrationRequestFromOneAddressIsRefusedAndWritesNothing() throws Exception {
        for (int i = 0; i < 5; i++) {
            // неудачные запросы тоже считаются
            mvc.perform(from("10.2.0.1", post("/api/v1/auth/register"))
                    .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        }

        mvc.perform(from("10.2.0.1", post("/api/v1/auth/register"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("username", "sixth", "password", randomPassword())))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"));

        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM app_user", Integer.class));
    }
}
