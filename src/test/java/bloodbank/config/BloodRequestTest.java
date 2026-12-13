package bloodbank.config;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Заявки на кровь: кто оставляет, кто видит и кто решает. */
class BloodRequestTest extends ApiTestSupport {

    private static final String MINE = "/api/v1/my/requests";
    private static final String ALL = "/api/v1/requests";

    private ResultActions ask(Account who, String hospital) throws Exception {
        return sendJson(post(MINE), who, json("bloodGroup", "A", "rhFactor", "NEGATIVE", "hospital", hospital));
    }

    private String askedId(Account who) throws Exception {
        return body(ask(who, "Городская больница").andExpect(status().isCreated()).andReturn()).get("id").asText();
    }

    private ResultActions decide(Account who, String id, String verb) throws Exception {
        return send(post(ALL + "/" + id + "/" + verb), who);
    }

    @Test
    void aUserSeesOnlyOwnRequests() throws Exception {
        Account aidar = user("aidar");
        Account damir = user("damir");
        askedId(aidar);

        send(get(MINE), aidar)
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("NEW"))
                .andExpect(jsonPath("$[0].hospital").value("Городская больница"));
        send(get(MINE), damir).andExpect(jsonPath("$").isEmpty());
        send(get(ALL), damir).andExpect(status().isForbidden());
    }

    @Test
    void withoutATokenOrWithTheWrongRoleItIsClosed() throws Exception {
        mvc.perform(get(MINE)).andExpect(status().isUnauthorized());
        mvc.perform(get(ALL)).andExpect(status().isUnauthorized());
        ask(technician("lab1"), "Больница").andExpect(status().isForbidden());
    }

    @Test
    void theTechnicianSeesAllButOnlyTheChiefDecides() throws Exception {
        Account aidar = user("aidar");
        Account lab = technician("lab1");
        Account boss = chief("boss");
        String id = askedId(aidar);

        send(get(ALL), lab).andExpect(status().isOk()).andExpect(jsonPath("$[0].username").value("aidar"));
        decide(lab, id, "approve").andExpect(status().isForbidden());
        decide(aidar, id, "approve").andExpect(status().isForbidden());

        decide(boss, id, "approve")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.decidedBy").value("boss"));
        // второе решение не проходит, статус остаётся прежним
        decide(boss, id, "reject").andExpect(status().isConflict());
        send(get(MINE), aidar)
                .andExpect(jsonPath("$[0].status").value("APPROVED"))
                .andExpect(jsonPath("$[0].decidedBy").doesNotExist());
    }

    @Test
    void anUnknownRequestIsNotFound() throws Exception {
        decide(chief("boss"), UUID.randomUUID().toString(), "reject").andExpect(status().isNotFound());
    }

    @Test
    void badRequestsAreNotSaved() throws Exception {
        Account aidar = user("aidar");

        ask(aidar, "   ").andExpect(status().isBadRequest());
        ask(aidar, "а".repeat(101)).andExpect(status().isBadRequest());
        sendJson(post(MINE), aidar, json("bloodGroup", "X", "rhFactor", "NEGATIVE", "hospital", "Больница"))
                .andExpect(status().isBadRequest());
        sendJson(post(MINE), aidar, "{}").andExpect(status().isBadRequest());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM blood_request", Integer.class));
    }

    @Test
    void noMoreThanThreeOpenRequests() throws Exception {
        Account aidar = user("aidar");
        Account boss = chief("boss");
        String first = askedId(aidar);
        askedId(aidar);
        askedId(aidar);

        ask(aidar, "Больница").andExpect(status().isConflict());
        // главврач решил одну: место освободилось
        decide(boss, first, "reject").andExpect(status().isOk());
        ask(aidar, "Больница").andExpect(status().isCreated());
    }
}
