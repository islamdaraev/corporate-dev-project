package bloodbank.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Список пакетов: только сотрудники, фильтр по статусу, ограничение размера страницы. */
class BloodUnitListTest extends ApiTestSupport {

    @Test
    void withoutATokenTheListIsClosed() throws Exception {
        mvc.perform(get(UNITS)).andExpect(status().isUnauthorized());
    }

    @Test
    void aPlainUserCannotSeeTheList() throws Exception {
        Account aidar = user("aidar");

        send(get(UNITS), aidar).andExpect(status().isForbidden());
    }

    @Test
    void staffSeeAllUnitsAndCanFilterByStatus() throws Exception {
        Account lab = technician("lab1");
        String first = createUnit(lab, "BU-2026-000901");
        createUnit(lab, "BU-2026-000902");
        assertEquals(200, move(lab, first, "test"));

        send(get(UNITS), lab)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        send(get(UNITS + "?status=TESTED"), lab)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].businessKey").value("BU-2026-000901"));
    }

    @Test
    void thePageSizeIsLimited() throws Exception {
        Account lab = technician("lab1");
        createUnit(lab, "BU-2026-000903");
        createUnit(lab, "BU-2026-000904");

        send(get(UNITS + "?size=1"), lab).andExpect(jsonPath("$.length()").value(1));
    }
}
