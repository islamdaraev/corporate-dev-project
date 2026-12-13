package bloodbank.config;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Главврач назначает и снимает лаборантов. Роль главврача через API не выдаётся. */
class RoleChangeTest extends ApiTestSupport {

    private ResultActions changeRole(Account who, String name, String role) throws Exception {
        return sendJson(put("/api/v1/users/" + name + "/role"), who, json("role", role));
    }

    private String roleInTable(String name) {
        return jdbc.queryForObject("SELECT role FROM app_user WHERE username = ?", String.class, name);
    }

    @Test
    void aNewTechnicianCanCreateAfterTheNextLogin() throws Exception {
        Account boss = chief("boss");
        Account aidar = user("aidar");

        changeRole(boss, "Aidar", "LAB_TECHNICIAN")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("LAB_TECHNICIAN"));

        // старый пропуск всё ещё говорит USER: известное ограничение, до 15 минут
        sendJson(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(UNITS), aidar,
                json("businessKey", "BU-2026-000901", "title", "x")).andExpect(status().isForbidden());
        Account again = new Account("aidar", aidar.password(), token("aidar", aidar.password()));
        createUnit(again, "BU-2026-000901");
    }

    @Test
    void nobodyBecomesChiefAndChiefsAreNotTouched() throws Exception {
        Account boss = chief("boss");
        user("aidar");

        changeRole(boss, "aidar", "CHIEF_PHYSICIAN").andExpect(status().isBadRequest());
        changeRole(boss, "boss", "USER")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROLE_CHANGE_FORBIDDEN"));
        changeRole(boss, "ghost", "USER").andExpect(status().isNotFound());
        changeRole(boss, "aidar", "ADMIN").andExpect(status().isBadRequest());

        assertEquals("USER", roleInTable("aidar"));
        assertEquals("CHIEF_PHYSICIAN", roleInTable("boss"));
    }

    @Test
    void aRecipientCannotBecomeATechnician() throws Exception {
        Account boss = chief("boss");
        user("aidar");
        String id = createUnit(boss, "BU-2026-000902");
        assertEquals(200, assign(boss, id, "aidar"));

        changeRole(boss, "aidar", "LAB_TECHNICIAN")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROLE_CHANGE_FORBIDDEN"));

        assertEquals("USER", roleInTable("aidar"));
    }

    @Test
    void onlyTheChiefLooksUpAndChangesUsers() throws Exception {
        Account boss = chief("boss");
        Account lab = technician("lab1");
        Account aidar = user("aidar");

        changeRole(lab, "aidar", "LAB_TECHNICIAN").andExpect(status().isForbidden());
        changeRole(aidar, "aidar", "LAB_TECHNICIAN").andExpect(status().isForbidden());
        send(get("/api/v1/users/aidar"), lab).andExpect(status().isForbidden());
        send(get("/api/v1/users/aidar"), boss)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        assertEquals("USER", roleInTable("aidar"));
    }
}
