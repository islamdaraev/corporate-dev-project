package bloodbank.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** PUT, PATCH и DELETE: что и в каком статусе можно менять. */
class EditDeleteTest extends ApiTestSupport {

    private int unitsInTable(String id) {
        return jdbc.queryForObject("SELECT count(*) FROM blood_unit WHERE id = ?::uuid", Integer.class, id);
    }

    @Test
    void putReplacesTheDescriptionAndClearsWhatWasNotSent() throws Exception {
        Account lab = technician("lab1");
        String id = createUnit(lab, "BU-2026-000951");
        sendJson(patch(UNITS + "/" + id), lab, "{\"bloodGroup\":\"A\",\"rhFactor\":\"NEGATIVE\"}")
                .andExpect(status().isOk());

        sendJson(put(UNITS + "/" + id), lab, "{\"title\":\"Плазма\",\"bloodGroup\":\"O\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Плазма"))
                .andExpect(jsonPath("$.bloodGroup").value("O"))
                .andExpect(jsonPath("$.rhFactor").doesNotExist());
    }

    @Test
    void patchChangesOnlyWhatWasSentAndNeverStatusNumberOrRecipient() throws Exception {
        Account lab = technician("lab1");
        user("aidar");
        String id = createUnit(lab, "BU-2026-000952");

        sendJson(patch(UNITS + "/" + id), lab, "{\"bloodGroup\":\"B\",\"status\":\"ISSUED\","
                + "\"businessKey\":\"BU-HACK\",\"recipient\":\"aidar\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Цельная кровь"))
                .andExpect(jsonPath("$.bloodGroup").value("B"))
                .andExpect(jsonPath("$.status").value("COLLECTED"))
                .andExpect(jsonPath("$.businessKey").value("BU-2026-000952"))
                .andExpect(jsonPath("$.recipient").doesNotExist());
        sendJson(patch(UNITS + "/" + id), lab, "{}").andExpect(status().isBadRequest());
        assertEquals(1, historyRows(id));
    }

    @Test
    void aReleasedUnitIsFrozen() throws Exception {
        Account lab = technician("lab1");
        String id = createUnit(lab, "BU-2026-000953");
        assertEquals(200, move(lab, id, "test"));
        sendJson(patch(UNITS + "/" + id), lab, "{\"bloodGroup\":\"A\"}").andExpect(status().isOk());
        assertEquals(200, move(lab, id, "release"));

        sendJson(patch(UNITS + "/" + id), lab, "{\"bloodGroup\":\"O\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("UNIT_LOCKED"));
        sendJson(put(UNITS + "/" + id), lab, "{\"title\":\"x\"}").andExpect(status().isConflict());

        send(get(UNITS + "/" + id), lab).andExpect(jsonPath("$.bloodGroup").value("A"));
    }

    @Test
    void theChiefDeletesOnlyACollectedUnitAndItsHistoryGoesWithIt() throws Exception {
        Account boss = chief("boss");
        Account lab = technician("lab1");
        String collected = createUnit(lab, "BU-2026-000954");
        String tested = createUnit(lab, "BU-2026-000955");
        assertEquals(200, move(lab, tested, "test"));

        send(delete(UNITS + "/" + collected), lab).andExpect(status().isForbidden());
        assertEquals(1, unitsInTable(collected));

        send(delete(UNITS + "/" + collected), boss).andExpect(status().isNoContent());
        assertEquals(0, unitsInTable(collected));
        assertEquals(0, historyRows(collected));
        send(delete(UNITS + "/" + collected), boss).andExpect(status().isNotFound());

        send(delete(UNITS + "/" + tested), boss)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("UNIT_LOCKED"));
        assertEquals(1, unitsInTable(tested));
    }
}
