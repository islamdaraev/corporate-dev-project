package bloodbank.config;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Проверка владельца (защита от IDOR / BOLA): пользователь видит только свои пакеты. */
class OwnershipTest extends ApiTestSupport {

    @Test
    void eachUserSeesOnlyHisOwnUnits() throws Exception {
        Account boss = chief("boss");
        Account aidar = user("aidar");
        Account dana = user("dana");
        String aidars = createUnit(boss, "BU-2026-000601");
        String danas = createUnit(boss, "BU-2026-000602");
        createUnit(boss, "BU-2026-000603"); // ничей
        assertEquals(200, assign(boss, aidars, "aidar"));
        assertEquals(200, assign(boss, danas, "dana"));

        send(get("/api/v1/my/blood-units"), aidar)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(aidars))
                .andExpect(jsonPath("$[0].title").doesNotExist())
                .andExpect(jsonPath("$[0].recipient").doesNotExist());
        send(get("/api/v1/my/blood-units"), dana)
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(danas));
    }

    @Test
    void someoneElsesUnitLooksExactlyLikeAMissingOne() throws Exception {
        Account boss = chief("boss");
        user("aidar");
        Account dana = user("dana");
        String aidars = createUnit(boss, "BU-2026-000604");
        assertEquals(200, assign(boss, aidars, "aidar"));
        String missing = UUID.randomUUID().toString();

        MvcResult foreign = send(get(UNITS + "/" + aidars + "/history"), dana).andReturn();
        MvcResult absent = send(get(UNITS + "/" + missing + "/history"), dana).andReturn();

        assertEquals(404, foreign.getResponse().getStatus());
        assertEquals(404, absent.getResponse().getStatus());
        assertEquals(body(absent).get("code"), body(foreign).get("code"));
        // тексты отличаются только самим id, который прислал спрашивающий
        assertEquals(body(absent).get("message").asText().replace(missing, "ID"),
                body(foreign).get("message").asText().replace(aidars, "ID"));
        // и полную карточку чужого пакета он тоже не получит
        send(get(UNITS + "/" + aidars), dana).andExpect(status().isForbidden());
    }

    @Test
    void afterTheRecipientIsReplacedTheFormerOneSeesNothing() throws Exception {
        Account boss = chief("boss");
        Account aidar = user("aidar");
        Account dana = user("dana");
        String id = createUnit(boss, "BU-2026-000605");
        assertEquals(200, assign(boss, id, "aidar"));
        assertEquals(200, historyStatus(aidar, id));

        assertEquals(200, assign(boss, id, "dana"));

        assertEquals(404, historyStatus(aidar, id));
        assertEquals(200, historyStatus(dana, id));
    }
}
