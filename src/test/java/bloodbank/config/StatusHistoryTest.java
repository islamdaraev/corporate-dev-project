package bloodbank.config;

import bloodbank.domain.BloodUnitId;
import bloodbank.domain.BloodUnitNumber;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** История пишется вместе со сменой статуса и только вместе с ней. */
class StatusHistoryTest extends ApiTestSupport {

    @Autowired
    BloodUnitService service;

    @Autowired
    PlatformTransactionManager transactions;

    @Test
    void theWholeWayGivesFourRowsInOrderWithDatesAndNames() throws Exception {
        Account lab = technician("lab1");
        Account boss = chief("boss");
        Account aidar = user("aidar");
        String id = createUnit(lab, "BU-2026-000701");
        assertEquals(200, move(lab, id, "test"));
        assertEquals(200, move(lab, id, "release"));
        assertEquals(200, assign(boss, id, "aidar"));
        assertEquals(200, move(boss, id, "issue"));

        send(get(UNITS + "/" + id + "/history"), lab)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].to").value("COLLECTED"))
                .andExpect(jsonPath("$[0].from").doesNotExist())
                .andExpect(jsonPath("$[1].to").value("TESTED"))
                .andExpect(jsonPath("$[2].to").value("RELEASED"))
                .andExpect(jsonPath("$[3].from").value("RELEASED"))
                .andExpect(jsonPath("$[3].to").value("ISSUED"))
                .andExpect(jsonPath("$[3].changedBy").value("boss"))
                .andExpect(jsonPath("$[3].migrated").value(false))
                .andExpect(jsonPath("$[3].changedAt", org.hamcrest.Matchers.endsWith("+05:00")));

        // получатель видит те же переходы и даты, но без имён сотрудников
        send(get(UNITS + "/" + id + "/history"), aidar)
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].changedBy").doesNotExist())
                .andExpect(jsonPath("$[3].changedBy").doesNotExist());
    }

    @Test
    void refusedMovesWriteNothing() throws Exception {
        Account lab = technician("lab1");
        Account boss = chief("boss");
        String id = createUnit(lab, "BU-2026-000702");

        assertEquals(409, move(lab, id, "release"));   // правила: сначала анализы
        assertEquals(403, move(lab, id, "issue"));     // роль
        assertEquals(409, move(boss, id, "issue"));    // правила

        assertEquals(1, historyRows(id));
    }

    @Test
    void ifTheTransactionRollsBackNeitherTheStatusNorTheHistoryRemains() {
        BloodUnitId id = BloodUnitId.newId();
        service.register(id, new BloodUnitNumber("BU-2026-000703"), "Цельная кровь", "tester");

        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            service.sendToTest(id, "tester");
            tx.setRollbackOnly(); // что-то пошло не так уже после записи
        });

        assertEquals("COLLECTED", statusInTable(id.toString()));
        assertEquals(1, historyRows(id.toString()));
    }

    @Test
    void theMigrationGivesOldUnitsOneMarkedRow() throws Exception {
        // так выглядит пакет, перенесённый миграцией V5: одна строка без имени и с пометкой
        Account lab = technician("lab1");
        String id = createUnit(lab, "BU-2026-000704");
        jdbc.update("DELETE FROM blood_unit_status_history WHERE unit_id = ?::uuid", id);
        String migration = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/resources/db/migration/V5__create_status_history.sql"));
        String backfill = migration.substring(migration.indexOf("INSERT INTO"));
        assertTrue(backfill.contains("true FROM blood_unit"));

        jdbc.execute(backfill.trim().replaceAll(";$", ""));

        send(get(UNITS + "/" + id + "/history"), lab)
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].to").value("COLLECTED"))
                .andExpect(jsonPath("$[0].migrated").value(true))
                .andExpect(jsonPath("$[0].changedBy").doesNotExist());
    }
}
