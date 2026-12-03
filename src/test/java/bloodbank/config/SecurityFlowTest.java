package bloodbank.config;

import bloodbank.domain.BloodUnitId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Вход, проверка токена на каждом запросе, закрытая выдача и открытые адреса. */
class SecurityFlowTest extends ApiTestSupport {

    @Autowired
    BloodUnitService service;

    @Autowired
    JwtEncoder encoder;

    @Autowired
    UserDetailsService details;

    /** Токен, подписанный нашим секретом, но с нужным издателем и сроком (для проверки отказов). */
    private String tokenWith(String issuer, Instant expiresAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject("boss")
                .issuedAt(expiresAt.minusSeconds(900))
                .expiresAt(expiresAt)
                .claim("roles", List.of("CHIEF_PHYSICIAN"))
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    // ---------- вход ----------

    @Test
    void loginGivesBearerTokenForNineHundredSeconds() throws Exception {
        Account aidar = user("aidar");

        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json("username", "aidar", "password", aidar.password())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.accessToken").isNotEmpty());
    }

    @Test
    void wrongPasswordAndUnknownUserGetTheSameAnswer() throws Exception {
        Account aidar = user("aidar");

        MvcResult wrongPassword = loginRequest("aidar", randomPassword());
        MvcResult unknownUser = loginRequest("nobody", aidar.password());

        for (MvcResult result : List.of(wrongPassword, unknownUser)) {
            assertEquals(401, result.getResponse().getStatus());
            assertEquals("UNAUTHENTICATED", body(result).get("code").asText());
            assertEquals("bad username or password", body(result).get("message").asText());
            assertFalse(result.getResponse().getContentAsString().contains(aidar.password()));
        }
    }

    @Test
    void blankUsernameAndBlankPasswordGive400NamingTheField() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json("username", "", "password", "x")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("username must not be blank"));
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json("username", "aidar", "password", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("password must not be blank"));
    }

    @Test
    void passwordsAreStoredAsBcryptHashesNotAsText() throws Exception {
        Account aidar = user("aidar");

        String stored = details.loadUserByUsername("aidar").getPassword();

        assertTrue(stored.startsWith("{bcrypt}"));
        assertFalse(stored.contains(aidar.password()));
    }

    // ---------- одна история от начала до конца ----------

    @Test
    void technicianIsForbiddenToIssueAndChiefSucceeds() throws Exception {
        Account lab = technician("lab1");
        Account boss = chief("boss");
        user("aidar");

        String id = createUnit(lab, "BU-2026-000501");
        assertEquals(200, move(lab, id, "test"));
        assertEquals(200, move(lab, id, "release"));
        assertEquals(200, assign(boss, id, "aidar"));

        // выдать лаборант не может: 403, и строка в таблице осталась прежней
        send(post(UNITS + "/" + id + "/issue"), lab)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("not allowed for your role"));
        assertEquals("RELEASED", statusInTable(id));

        assertEquals(200, move(boss, id, "issue"));
        assertEquals("ISSUED", statusInTable(id));

        // второй раз выдать нельзя: правила, не 200, строка не меняется
        send(post(UNITS + "/" + id + "/issue"), boss)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));
        assertEquals("ISSUED", statusInTable(id));
    }

    @Test
    void chiefCannotIssueACollectedUnitAndTheRowStaysTheSame() throws Exception {
        Account boss = chief("boss");
        String id = createUnit(boss, "BU-2026-000502");

        send(post(UNITS + "/" + id + "/issue"), boss)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));

        assertEquals("COLLECTED", statusInTable(id));
    }

    // ---------- проверка токена на каждом запросе ----------

    @Test
    void meReadsTheNameAndTheRoleFromTheRealToken() throws Exception {
        send(get("/api/me"), user("aidar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("aidar"))
                .andExpect(jsonPath("$.authorities[0]").value("ROLE_USER"));
    }

    @Test
    void tokenWithEditedRoleIsRefusedBecauseTheSignatureDoesNotMatch() throws Exception {
        String[] parts = user("aidar").token().split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        String forged = payload.replace("\"USER\"", "\"CHIEF_PHYSICIAN\"");
        String forgedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(forged.getBytes(StandardCharsets.UTF_8));
        String forgedToken = parts[0] + "." + forgedPayload + "." + parts[2];

        mvc.perform(get("/api/me").header("Authorization", "Bearer " + forgedToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("valid token required"));
    }

    @Test
    void expiredForeignAndBrokenTokensAreRefused() throws Exception {
        String expired = tokenWith("bloodbank", Instant.now().minus(Duration.ofHours(2)));
        String foreign = tokenWith("helpdesk", Instant.now().plus(Duration.ofMinutes(15)));

        for (String bad : List.of(expired, foreign, "hello")) {
            mvc.perform(get("/api/me").header("Authorization", "Bearer " + bad))
                    .andExpect(status().isUnauthorized());
        }
    }

    // ---------- второй замок: метод сервиса ----------

    @Test
    @WithMockUser(roles = "LAB_TECHNICIAN")
    void methodLocksStopTheTechnicianEvenWithoutTheUrlRule() {
        BloodUnitId id = BloodUnitId.newId();

        assertThrows(AccessDeniedException.class, () -> service.issue(id, "lab1"));
        assertThrows(AccessDeniedException.class, () -> service.delete(id, "lab1"));
        assertThrows(AccessDeniedException.class, () -> service.assignRecipient(id, "aidar", "lab1"));
        assertThrows(AccessDeniedException.class,
                () -> userService.changeRole("aidar", bloodbank.domain.Role.LAB_TECHNICIAN, "lab1"));
    }

    // ---------- открытые и закрытые адреса ----------

    @Test
    void healthAndSwaggerAreOpenWithoutToken() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/swagger-ui.html")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/")).andExpect(status().isOk());
    }

    @Test
    void swaggerSpecNamesTheNewRequestsAndTheirStatuses() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/auth/register'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/register'].post.responses['429']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/login'].post.responses['401']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/blood-units/{id}'].put.responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/blood-units/{id}'].patch.responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/blood-units/{id}'].delete.responses['204']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/blood-units/{id}/issue'].post.responses['403']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/blood-units/{id}/history'].get.responses['404']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/blood-units/{id}/recipient'].put.responses['403']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/my/blood-units'].get.responses['403']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/users/{username}/role'].put.responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/me'].get.responses['401']").exists());
    }

    @Test
    void envAndHeapdumpDoNotExistForAnyone() throws Exception {
        // не опубликованы, поэтому 404 и без токена, и у главврача: открыть их нельзя ничем
        mvc.perform(get("/actuator/env")).andExpect(status().isNotFound());
        mvc.perform(get("/actuator/heapdump")).andExpect(status().isNotFound());
        mvc.perform(get("/actuator/metrics")).andExpect(status().isNotFound());
        send(get("/actuator/env"), chief("boss")).andExpect(status().isNotFound());
    }
}
