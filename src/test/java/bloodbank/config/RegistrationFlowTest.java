package bloodbank.config;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Открытая регистрация: кто угодно может зарегистрироваться, но получает только роль USER. */
class RegistrationFlowTest extends ApiTestSupport {

    private ResultActions register(String content) throws Exception {
        return mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(content));
    }

    private int usersInTable() {
        return jdbc.queryForObject("SELECT count(*) FROM app_user", Integer.class);
    }

    @Test
    void registrationCreatesAUserAndHeCanLogIn() throws Exception {
        String password = randomPassword();

        register(json("username", "Aidar", "password", password))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("aidar"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.accessToken").doesNotExist());

        assertEquals(200, loginRequest("AIDAR", password).getResponse().getStatus());
    }

    @Test
    void theRoleFromTheRequestIsIgnored() throws Exception {
        register("{\"username\":\"hacker\",\"password\":\"" + randomPassword()
                + "\",\"role\":\"CHIEF_PHYSICIAN\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("USER"));

        assertEquals("USER", jdbc.queryForObject("SELECT role FROM app_user WHERE username = 'hacker'", String.class));
    }

    @Test
    void aTakenNameInAnyCaseGives409AndTheOldRowIsNotChanged() throws Exception {
        Account first = user("aidar");

        register(json("username", "AiDaR", "password", randomPassword()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USERNAME_TAKEN"));

        assertEquals(1, usersInTable());
        assertEquals(200, loginRequest("aidar", first.password()).getResponse().getStatus());
    }

    @Test
    void badNamesAndPasswordsGive400AndNothingIsWritten() throws Exception {
        String good = randomPassword();
        String[][] bad = {
                {"ab", good, "username"},                       // короткое имя
                {"имя", good, "username"},                      // не латиница
                {"a b c", good, "username"},                    // пробелы
                {"x'; DROP TABLE app_user;--", good, "username"},
                {"aidar", "short12", "password"},               // 7 символов
                {"aidar", "ы".repeat(37), "password"},          // 37 символов, но 74 байта
                {"aidarlong", "AidarLong", "password"},         // равен имени
        };
        for (String[] row : bad) {
            register(json("username", row[0], "password", row[1]))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION"))
                    .andExpect(jsonPath("$.message", org.hamcrest.Matchers.startsWith(row[2])));
        }
        register("{}").andExpect(status().isBadRequest());

        assertEquals(0, usersInTable());
    }

    @Test
    void aRegisteredUserIsForbiddenEverythingButWatching() throws Exception {
        Account aidar = user("aidar");

        sendJson(post(UNITS), aidar, json("businessKey", "BU-1", "title", "x")).andExpect(status().isForbidden());
        send(get("/api/v1/users/aidar"), aidar).andExpect(status().isForbidden());
        send(get("/api/v1/my/blood-units"), aidar).andExpect(status().isOk());
        send(get("/api/me"), aidar).andExpect(jsonPath("$.authorities[0]").value("ROLE_USER"));

        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM blood_unit", Integer.class));
    }
}
