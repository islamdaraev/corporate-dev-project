package bloodbank.config;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Данные из регистрации и поиск получателя по ИИН или почте. ИИН здесь выдуманные. */
class ProfileAndSearchTest extends ApiTestSupport {

    private static final String IIN = "000000000123";

    private ResultActions register(String name, String iin, String phone, String email) throws Exception {
        return mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json("username", name, "password", randomPassword(), "fullName", "Дамир Тестов",
                        "iin", iin, "phone", phone, "email", email)));
    }

    private ResultActions search(Account who, String query) throws Exception {
        return sendJson(post("/api/v1/users/search"), who, json("query", query));
    }

    private int users() {
        return jdbc.queryForObject("SELECT count(*) FROM app_user", Integer.class);
    }

    @Test
    void theProfileIsSavedAndTheIinIsNeverReturnedInFull() throws Exception {
        String password = randomPassword();
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json("username", "damir", "password", password, "fullName", " Дамир Тестов ",
                                "iin", IIN, "phone", "+7 (700) 000-00-00", "email", "Damir@Example.com")))
                .andExpect(status().isCreated());
        Account damir = new Account("damir", password, token("damir", password));

        var result = send(get("/api/v1/my/profile"), damir)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Дамир Тестов"))
                .andExpect(jsonPath("$.iinLast4").value("0123"))
                .andExpect(jsonPath("$.phone").value("+77000000000"))
                .andExpect(jsonPath("$.email").value("damir@example.com"))
                .andReturn();
        assertFalse(result.getResponse().getContentAsString().contains(IIN));
    }

    @Test
    void wrongDataIsRejectedAndNothingIsSaved() throws Exception {
        register("a1x", "12345", "+77000000000", "a@example.com").andExpect(status().isBadRequest());
        register("a2x", IIN, "abc", "a@example.com").andExpect(status().isBadRequest());
        register("a3x", IIN, "+77000000000", "no-at-sign").andExpect(status().isBadRequest());
        assertEquals(0, users());
    }

    @Test
    void twoPeopleCannotShareAnIinOrAnEmail() throws Exception {
        register("damir", IIN, "+77000000000", "damir@example.com").andExpect(status().isCreated());

        register("damir1", IIN, "+77000000000", "other@example.com")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTACT_TAKEN"));
        register("damir2", "000000000456", "+77000000000", "DAMIR@example.com")
                .andExpect(status().isConflict());
        assertEquals(1, users());
    }

    @Test
    void theChiefFindsTheRightDamirByIinOrEmail() throws Exception {
        register("damir", IIN, "+77000000000", "damir@example.com");
        register("damir1", "000000000456", "+77000000000", "damir1@example.com");
        Account boss = chief("boss");

        search(boss, "000000000456").andExpect(status().isOk()).andExpect(jsonPath("$.username").value("damir1"));
        search(boss, " Damir@Example.com ").andExpect(status().isOk()).andExpect(jsonPath("$.username").value("damir"));
        search(boss, "damir1").andExpect(status().isOk()).andExpect(jsonPath("$.iinLast4").value("0456"));
        search(boss, "000000000999").andExpect(status().isNotFound());
        search(boss, "nobody@example.com").andExpect(status().isNotFound());
        search(boss, "   ").andExpect(status().isBadRequest());
    }

    @Test
    void twelveDigitsAreNeverReadAsAUsername() throws Exception {
        userService.register("000000000777", randomPassword());
        search(chief("boss"), "000000000777").andExpect(status().isNotFound());
    }

    @Test
    void onlyTheChiefMaySearch() throws Exception {
        Account aidar = user("aidar");
        Account lab = technician("lab1");

        search(aidar, "aidar").andExpect(status().isForbidden());
        search(lab, "aidar").andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/users/search")).andExpect(status().isUnauthorized());
        send(get("/api/v1/my/profile"), lab).andExpect(status().isForbidden());
    }
}
