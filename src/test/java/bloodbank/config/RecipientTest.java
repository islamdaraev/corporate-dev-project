package bloodbank.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Получатель пакета: назначает только главврач, без получателя пакет не выдаётся. */
class RecipientTest extends ApiTestSupport {

    private String recipientInTable(String id) {
        return jdbc.queryForObject("SELECT u.username FROM blood_unit b LEFT JOIN app_user u "
                + "ON u.id = b.recipient_id WHERE b.id = ?::uuid", String.class, id);
    }

    private String released(Account who, String number) throws Exception {
        String id = createUnit(who, number);
        assertEquals(200, move(who, id, "test"));
        assertEquals(200, move(who, id, "release"));
        return id;
    }

    @Test
    void withoutARecipientTheUnitIsNotIssued() throws Exception {
        Account boss = chief("boss");
        String id = released(boss, "BU-2026-000801");

        send(post(UNITS + "/" + id + "/issue"), boss)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_RECIPIENT"));

        assertEquals("RELEASED", statusInTable(id));
        assertEquals(3, historyRows(id));
    }

    @Test
    void whoAssignedAndWhenIsSavedAndStaffSeeTheRecipient() throws Exception {
        Account boss = chief("boss");
        Account lab = technician("lab1");
        user("aidar");
        String id = createUnit(lab, "BU-2026-000802");

        assertEquals(200, assign(boss, id, "AIDAR"));

        assertEquals("aidar", recipientInTable(id));
        assertEquals("boss", jdbc.queryForObject(
                "SELECT recipient_assigned_by FROM blood_unit WHERE id = ?::uuid", String.class, id));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM blood_unit "
                + "WHERE id = ?::uuid AND recipient_assigned_at IS NOT NULL", Integer.class, id));
        send(get(UNITS + "/" + id), lab).andExpect(jsonPath("$.recipient").value("aidar"));
    }

    @Test
    void onlyTheChiefAssignsAndOnlyToAUser() throws Exception {
        Account boss = chief("boss");
        Account lab = technician("lab1");
        Account aidar = user("aidar");
        String id = createUnit(lab, "BU-2026-000803");

        assertEquals(403, assign(lab, id, "aidar"));
        assertEquals(403, assign(aidar, id, "aidar"));
        assertEquals(400, assign(boss, id, "lab1"));
        assertEquals(400, assign(boss, id, "boss"));
        assertEquals(404, assign(boss, id, "ghost"));
        assertEquals(404, assign(boss, java.util.UUID.randomUUID().toString(), "aidar"));

        assertNull(recipientInTable(id));
    }

    @Test
    void theRecipientOfAnIssuedUnitCannotBeChanged() throws Exception {
        Account boss = chief("boss");
        user("aidar");
        user("dana");
        String id = released(boss, "BU-2026-000804");
        assertEquals(200, assign(boss, id, "aidar"));
        assertEquals(200, move(boss, id, "issue"));

        assertEquals(409, assign(boss, id, "dana"));

        assertEquals("aidar", recipientInTable(id));
    }
}
