package bloodbank.config;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Списание пакета и статистика: кому можно, кому нельзя и что остаётся в базе. */
class DiscardAndStatsTest extends ApiTestSupport {

    private static final String STATS = "/api/v1/stats";

    private int discard(Account who, String id, String reason) throws Exception {
        return sendJson(post(UNITS + "/" + id + "/discard"), who, json("reason", reason))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void withoutATokenBothAreClosed() throws Exception {
        mvc.perform(post(UNITS + "/" + UUID.randomUUID() + "/discard")).andExpect(status().isUnauthorized());
        mvc.perform(get(STATS)).andExpect(status().isUnauthorized());
    }

    @Test
    void aPlainUserCanNeitherDiscardNorSeeStats() throws Exception {
        String id = createUnit(technician("lab1"), "BU-2026-000801");
        Account aidar = user("aidar");

        assertEquals(403, discard(aidar, id, "брак"));
        send(get(STATS), aidar).andExpect(status().isForbidden());
        assertEquals("COLLECTED", statusInTable(id));
    }

    @Test
    void aTechnicianDiscardsAUnitAndItGoesToHistory() throws Exception {
        Account lab = technician("lab1");
        String id = createUnit(lab, "BU-2026-000802");

        sendJson(post(UNITS + "/" + id + "/discard"), lab, json("reason", "пакет повреждён"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISCARDED"));
        assertEquals("DISCARDED", statusInTable(id));
        assertEquals(2, historyRows(id)); // заведён и списан
    }

    @Test
    void aReleasedUnitCanBeDiscardedButOnlyOnce() throws Exception {
        Account boss = chief("boss");
        String id = createUnit(boss, "BU-2026-000803");
        assertEquals(200, move(boss, id, "test"));
        assertEquals(200, move(boss, id, "release"));

        assertEquals(200, discard(boss, id, "истёк срок"));
        assertEquals(409, discard(boss, id, "ещё раз"));
    }

    @Test
    void anIssuedUnitCannotBeDiscarded() throws Exception {
        Account boss = chief("boss");
        user("aidar");
        String id = createUnit(boss, "BU-2026-000804");
        assertEquals(200, move(boss, id, "test"));
        assertEquals(200, move(boss, id, "release"));
        assertEquals(200, assign(boss, id, "aidar"));
        assertEquals(200, move(boss, id, "issue"));

        assertEquals(409, discard(boss, id, "поздно"));
        assertEquals("ISSUED", statusInTable(id));
    }

    @Test
    void theReasonIsRequiredAndNotLongerThan200() throws Exception {
        Account lab = technician("lab1");
        String id = createUnit(lab, "BU-2026-000805");

        assertEquals(400, discard(lab, id, "   "));
        assertEquals(400, discard(lab, id, "а".repeat(201)));
        sendJson(post(UNITS + "/" + id + "/discard"), lab, "{}").andExpect(status().isBadRequest());
        assertEquals("COLLECTED", statusInTable(id));

        assertEquals(200, discard(lab, id, "а".repeat(200)));
    }

    @Test
    void anUnknownUnitIsNotFound() throws Exception {
        assertEquals(404, discard(technician("lab1"), UUID.randomUUID().toString(), "брак"));
    }

    @Test
    void onlyTheChiefSeesStats() throws Exception {
        Account lab = technician("lab1");
        Account boss = chief("boss");
        send(get(STATS), boss)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());

        createUnit(lab, "BU-2026-000806");
        createUnit(lab, "BU-2026-000807");
        assertEquals(200, discard(lab, createUnit(lab, "BU-2026-000808"), "брак"));

        send(get(STATS), lab).andExpect(status().isForbidden());
        send(get(STATS), boss)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.COLLECTED").value(2))
                .andExpect(jsonPath("$.DISCARDED").value(1));
    }
}
