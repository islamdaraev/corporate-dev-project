package bloodbank.config;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Журнал действий и запас по группам: только главврач, всё берётся из базы. */
class AuditAndStockTest extends ApiTestSupport {

    private static final String AUDIT = "/api/v1/audit";
    private static final String STOCK = "/api/v1/stats/stock";

    @Test
    void onlyTheChiefSeesThem() throws Exception {
        Account aidar = user("aidar");
        Account lab = technician("lab1");
        for (String url : new String[]{AUDIT, STOCK}) {
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
            send(get(url), aidar).andExpect(status().isForbidden());
            send(get(url), lab).andExpect(status().isForbidden());
        }
    }

    @Test
    void theJournalShowsWhoDidWhatNewestFirstAndFilters() throws Exception {
        Account lab = technician("lab1");
        Account boss = chief("boss");
        String id = createUnit(lab, "BU-2026-000951");
        assertEquals(200, move(boss, id, "test"));

        send(get(AUDIT), boss)
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].changedBy").value("boss"))
                .andExpect(jsonPath("$[0].to").value("TESTED"))
                .andExpect(jsonPath("$[0].businessKey").value("BU-2026-000951"));
        send(get(AUDIT + "?user=LAB1"), boss)
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].to").value("COLLECTED"));

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Almaty"));
        send(get(AUDIT + "?date=" + today), boss).andExpect(jsonPath("$.length()").value(2));
        send(get(AUDIT + "?date=" + today.minusDays(1)), boss).andExpect(jsonPath("$").isEmpty());
        send(get(AUDIT + "?date=вчера"), boss).andExpect(status().isBadRequest());
    }

    @Test
    void theStockCountsOnlyReleasedUnitsByGroup() throws Exception {
        Account boss = chief("boss");
        String released = createGroupUnit(boss, "BU-2026-000952");
        createGroupUnit(boss, "BU-2026-000953"); // только собран: в запас не идёт
        assertEquals(200, move(boss, released, "test"));
        assertEquals(200, move(boss, released, "release"));

        send(get(STOCK), boss)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.A_POSITIVE").value(1));
    }

    private String createGroupUnit(Account who, String number) throws Exception {
        var result = sendJson(post(UNITS), who, json("businessKey", number, "title", "Цельная кровь",
                "bloodGroup", "A", "rhFactor", "POSITIVE")).andReturn();
        assertEquals(201, result.getResponse().getStatus());
        return body(result).get("id").asText();
    }
}
