package bloodbank.handler;

import bloodbank.config.Application;
import bloodbank.config.BloodUnitService;
import bloodbank.config.UserService;
import bloodbank.domain.BloodUnitId;
import bloodbank.domain.AppUser;
import bloodbank.domain.BloodUnitNumber;
import bloodbank.domain.BloodUnitStatus;
import bloodbank.domain.BloodUnitView;
import bloodbank.domain.ForbiddenTransition;
import bloodbank.domain.RecipientMissing;
import bloodbank.domain.Role;
import bloodbank.domain.StatusChange;
import bloodbank.domain.UnitLocked;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static bloodbank.handler.TestTokens.chief;
import static bloodbank.handler.TestTokens.technician;
import static bloodbank.handler.TestTokens.user;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Строки таблицы прав из README, по одной на тест. Цепочка фильтров настоящая, сервис замокан.
 * Главное в каждом "нельзя": сервис не вызван, значит до таблицы и до больницы дело не дошло.
 */
@WebMvcTest({BloodUnitController.class, MeController.class, MyUnitsController.class, UserController.class})
@ContextConfiguration(classes = Application.class)
@Import(SecurityConfig.class)
class SecurityRulesTest {

    private static final UUID ID = UUID.randomUUID();
    private static final String UNIT = "/api/v1/blood-units/" + ID;

    @Autowired
    MockMvc mvc;

    @MockBean
    BloodUnitService service;

    @MockBean
    UserService users;

    @MockBean
    JwtDecoder jwtDecoder;

    private static BloodUnitView issuedUnit() {
        return new BloodUnitView(new BloodUnitId(ID.toString()), new BloodUnitNumber("BU-2026-000001"),
                BloodUnitStatus.ISSUED, "Цельная кровь", null, null);
    }

    // ---------- нет токена: 401 ----------

    @Test
    void readWithoutTokenGives401AndServiceIsNotCalled() throws Exception {
        mvc.perform(get(UNIT))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.message").value("valid token required"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());

        verifyNoInteractions(service);
    }

    @Test
    void createWithoutTokenGives401NotCreated() throws Exception {
        mvc.perform(post("/api/v1/blood-units").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessKey\":\"BU-2026-000001\",\"title\":\"x\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        verifyNoInteractions(service);
    }

    @Test
    void issueWithoutTokenGives401AndServiceIsNotCalled() throws Exception {
        mvc.perform(post(UNIT + "/issue"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        verifyNoInteractions(service);
    }

    @Test
    void garbageTokenGives401() throws Exception {
        when(jwtDecoder.decode(any())).thenThrow(new BadJwtException("not a jwt"));

        mvc.perform(get(UNIT).header("Authorization", "Bearer hello"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.message").value("valid token required"));

        verifyNoInteractions(service);
    }

    @Test
    void correlationIdIsEchoedIn401() throws Exception {
        mvc.perform(get(UNIT).header("X-Correlation-Id", "desk-4421"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.correlationId").value("desk-4421"));
    }

    // ---------- закрытое действие: лаборант 403, главврач успех ----------

    @Test
    void technicianCannotIssueGives403AndServiceIsNotCalled() throws Exception {
        mvc.perform(post(UNIT + "/issue").with(technician()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("not allowed for your role"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());

        verifyNoInteractions(service);
    }

    @Test
    void correlationIdIsEchoedIn403() throws Exception {
        mvc.perform(post(UNIT + "/issue").with(technician()).header("X-Correlation-Id", "desk-4422"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.correlationId").value("desk-4422"));
    }

    @Test
    void chiefCanIssueAndTheNameComesFromTheTokenNotFromTheBody() throws Exception {
        when(service.issue(any(BloodUnitId.class), eq("chief"))).thenReturn(issuedUnit());

        // в теле пытаемся подсунуть чужое имя и роль: контроллер их вообще не читает
        mvc.perform(post(UNIT + "/issue").with(chief())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actor\":\"hacker\",\"role\":\"CHIEF_PHYSICIAN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"));

        verify(service).issue(any(BloodUnitId.class), eq("chief"));
    }

    @Test
    void policyForbidsTheMoveGives409AndNotOk() throws Exception {
        when(service.issue(any(BloodUnitId.class), any()))
                .thenThrow(new ForbiddenTransition("Нельзя перевести пакет из COLLECTED в ISSUED"));

        mvc.perform(post(UNIT + "/issue").with(chief()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));
    }

    @Test
    void methodLockInTheServiceGives403NotInternalError() throws Exception {
        // второй замок (@PreAuthorize) бросает AccessDeniedException уже внутри контроллера
        when(service.issue(any(BloodUnitId.class), any())).thenThrow(new AccessDeniedException("method lock"));

        mvc.perform(post(UNIT + "/issue").with(chief()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    // ---------- действия, которые доступны обеим ролям ----------

    @Test
    void technicianCanSendToTestAndTheNameComesFromTheToken() throws Exception {
        when(service.sendToTest(any(BloodUnitId.class), eq("technician"))).thenReturn(issuedUnit());

        mvc.perform(post(UNIT + "/test").with(technician()))
                .andExpect(status().isOk());

        verify(service).sendToTest(any(BloodUnitId.class), eq("technician"));
    }

    @Test
    void technicianCanRelease() throws Exception {
        when(service.release(any(BloodUnitId.class), eq("technician"))).thenReturn(issuedUnit());

        mvc.perform(post(UNIT + "/release").with(technician()))
                .andExpect(status().isOk());
    }

    @Test
    void readWithTechnicianTokenReachesTheService() throws Exception {
        when(service.require(any(BloodUnitId.class))).thenReturn(issuedUnit());

        mvc.perform(get(UNIT).with(technician()))
                .andExpect(status().isOk());

        verify(service).require(any(BloodUnitId.class));
    }

    // ---------- GET /api/me ----------

    @Test
    void meReturnsTheNameAndTheRoleFromTheToken() throws Exception {
        mvc.perform(get("/api/me").with(technician()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("technician"))
                .andExpect(jsonPath("$.authorities[0]").value("ROLE_LAB_TECHNICIAN"));
    }

    @Test
    void meWithoutTokenGives401() throws Exception {
        mvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    // ---------- всё остальное запрещено ----------

    @Test
    void anythingElseWithATokenGives403() throws Exception {
        mvc.perform(get("/something-else").with(chief()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void anythingElseWithoutTokenGives401() throws Exception {
        mvc.perform(get("/something-else"))
                .andExpect(status().isUnauthorized());
    }

    // ---------- USER: только свои пакеты ----------

    private static final String BODY = "{\"title\":\"x\",\"username\":\"aidar\",\"role\":\"LAB_TECHNICIAN\"}";

    private static List<StatusChange> oneRow() {
        return List.of(new StatusChange(null, BloodUnitStatus.COLLECTED,
                OffsetDateTime.parse("2026-11-28T05:15:00Z"), "lab1", false));
    }

    @Test
    void userCannotCreateReadFullCardOrChangeStatus() throws Exception {
        mvc.perform(post("/api/v1/blood-units").with(user("aidar")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"businessKey\":\"BU-1\",\"title\":\"x\"}")).andExpect(status().isForbidden());
        mvc.perform(get(UNIT).with(user("aidar"))).andExpect(status().isForbidden());
        mvc.perform(post(UNIT + "/test").with(user("aidar"))).andExpect(status().isForbidden());
        mvc.perform(post(UNIT + "/release").with(user("aidar"))).andExpect(status().isForbidden());
        mvc.perform(post(UNIT + "/issue").with(user("aidar"))).andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void userCannotEditDeleteAssignOrTouchUsers() throws Exception {
        mvc.perform(put(UNIT).with(user("aidar")).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        mvc.perform(patch(UNIT).with(user("aidar")).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        mvc.perform(delete(UNIT).with(user("aidar"))).andExpect(status().isForbidden());
        mvc.perform(put(UNIT + "/recipient").with(user("aidar")).contentType(MediaType.APPLICATION_JSON)
                .content(BODY)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/users/aidar").with(user("aidar"))).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/users/aidar/role").with(user("aidar")).contentType(MediaType.APPLICATION_JSON)
                .content(BODY)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(service, users);
    }

    @Test
    void myUnitsAreAskedForTheNameFromTheToken() throws Exception {
        when(service.myUnits("aidar")).thenReturn(List.of(issuedUnit()));

        mvc.perform(get("/api/v1/my/blood-units?username=dana").with(user("aidar")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("ISSUED"))
                .andExpect(jsonPath("$[0].title").doesNotExist());

        // параметр username из адреса никто не читает: имя только из токена
        verify(service).myUnits("aidar");
    }

    @Test
    void staffHaveNoMyUnits() throws Exception {
        mvc.perform(get("/api/v1/my/blood-units").with(technician())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/my/blood-units").with(chief())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/my/blood-units")).andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    void historyForUserIsAskedAsNotStaffAndHasNoNames() throws Exception {
        when(service.history(any(BloodUnitId.class), eq("aidar"), eq(false))).thenReturn(oneRow());

        mvc.perform(get(UNIT + "/history").with(user("aidar")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].to").value("COLLECTED"))
                .andExpect(jsonPath("$[0].changedAt").value("2026-11-28T10:15:00+05:00"))
                .andExpect(jsonPath("$[0].changedBy").doesNotExist());
    }

    @Test
    void historyForStaffHasNames() throws Exception {
        when(service.history(any(BloodUnitId.class), eq("technician"), eq(true))).thenReturn(oneRow());

        mvc.perform(get(UNIT + "/history").with(technician()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].changedBy").value("lab1"));
    }

    @Test
    void historyWithoutTokenGives401() throws Exception {
        mvc.perform(get(UNIT + "/history")).andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    // ---------- только главврач ----------

    @Test
    void technicianCannotAssignDeleteOrTouchUsers() throws Exception {
        mvc.perform(put(UNIT + "/recipient").with(technician()).contentType(MediaType.APPLICATION_JSON)
                .content(BODY)).andExpect(status().isForbidden());
        mvc.perform(delete(UNIT).with(technician())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/users/aidar").with(technician())).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/users/aidar/role").with(technician()).contentType(MediaType.APPLICATION_JSON)
                .content(BODY)).andExpect(status().isForbidden());

        verifyNoInteractions(service, users);
    }

    @Test
    void chiefCanAssignRecipientAndHisNameComesFromTheToken() throws Exception {
        when(service.assignRecipient(any(BloodUnitId.class), eq("aidar"), eq("chief"))).thenReturn(issuedUnit());

        mvc.perform(put(UNIT + "/recipient").with(chief()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"aidar\",\"actor\":\"hacker\"}")).andExpect(status().isOk());

        verify(service).assignRecipient(any(BloodUnitId.class), eq("aidar"), eq("chief"));
    }

    @Test
    void chiefCanDeleteAndGets204() throws Exception {
        mvc.perform(delete(UNIT).with(chief())).andExpect(status().isNoContent());

        verify(service).delete(any(BloodUnitId.class), eq("chief"));
    }

    @Test
    void chiefCanChangeARole() throws Exception {
        when(users.changeRole("aidar", Role.LAB_TECHNICIAN, "chief"))
                .thenReturn(new AppUser(UUID.randomUUID(), "aidar", "{bcrypt}hash", Role.LAB_TECHNICIAN));

        mvc.perform(put("/api/v1/users/aidar/role").with(chief()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"LAB_TECHNICIAN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("LAB_TECHNICIAN"))
                // хэш пароля наружу не выходит
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    // ---------- изменение пакета: статус и получателя через него не поменять ----------

    @Test
    void patchPassesOnlyDescriptionFieldsAndIgnoresStatusAndRecipient() throws Exception {
        when(service.patch(any(BloodUnitId.class), eq("новое"), isNull(), isNull(), eq("technician")))
                .thenReturn(issuedUnit());

        mvc.perform(patch(UNIT).with(technician()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"новое\",\"status\":\"ISSUED\",\"recipient\":\"hacker\"}"))
                .andExpect(status().isOk());

        verify(service).patch(any(BloodUnitId.class), eq("новое"), isNull(), isNull(), eq("technician"));
    }

    @Test
    void putWithBlankTitleGives400() throws Exception {
        mvc.perform(put(UNIT).with(technician()).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"));

        verifyNoInteractions(service);
    }

    @Test
    void lockedUnitAndMissingRecipientGive409WithTheirOwnCodes() throws Exception {
        when(service.replace(any(BloodUnitId.class), any(), any(), any(), any()))
                .thenThrow(new UnitLocked("заморожен"));
        when(service.issue(any(BloodUnitId.class), any())).thenThrow(new RecipientMissing());

        mvc.perform(put(UNIT).with(technician()).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"x\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("UNIT_LOCKED"));
        mvc.perform(post(UNIT + "/issue").with(chief()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_RECIPIENT"));
    }
}
