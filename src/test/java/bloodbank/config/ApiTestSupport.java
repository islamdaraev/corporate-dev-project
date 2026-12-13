package bloodbank.config;

import bloodbank.domain.Role;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Общая основа тестов "всё по-настоящему": настоящие вход, токен, цепочка фильтров и PostgreSQL.
 * Пользователи создаются в каждом тесте заново, пароли случайные: строк с паролями в git нет.
 */
@SpringBootTest(classes = Application.class)
@AutoConfigureMockMvc
abstract class ApiTestSupport {

    static final String UNITS = "/api/v1/blood-units";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper mapper;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    UserService userService;

    /** Кто вошёл: имя, пароль и полученный токен. */
    record Account(String name, String password, String token) {
        String bearer() {
            return "Bearer " + token;
        }
    }

    @BeforeEach
    void emptyTables() {
        // сначала пакеты (они ссылаются на пользователей), история уходит каскадом
        jdbc.update("DELETE FROM blood_unit");
        jdbc.update("DELETE FROM app_user");
    }

    static String randomPassword() {
        return "Pw-" + UUID.randomUUID();
    }

    MvcResult loginRequest(String username, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json("username", username, "password", password))).andReturn();
    }

    String token(String username, String password) throws Exception {
        MvcResult result = loginRequest(username, password);
        assertEquals(200, result.getResponse().getStatus());
        return body(result).get("accessToken").asText();
    }

    Account user(String name) throws Exception {
        String password = randomPassword();
        userService.register(name, password);
        return new Account(name, password, token(name, password));
    }

    Account technician(String name) throws Exception {
        String password = randomPassword();
        userService.register(name, password);
        jdbc.update("UPDATE app_user SET role = ? WHERE username = ?", Role.LAB_TECHNICIAN.name(), name);
        return new Account(name, password, token(name, password));
    }

    Account chief(String name) throws Exception {
        String password = randomPassword();
        userService.createFirstChief(name, password);
        return new Account(name, password, token(name, password));
    }

    /** JSON из пар "имя поля, значение". */
    String json(String... pairs) throws Exception {
        var node = mapper.createObjectNode();
        for (int i = 0; i < pairs.length; i += 2) {
            node.put(pairs[i], pairs[i + 1]);
        }
        return mapper.writeValueAsString(node);
    }

    JsonNode body(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    ResultActions send(MockHttpServletRequestBuilder request, Account who) throws Exception {
        return mvc.perform(request.header("Authorization", who.bearer()));
    }

    ResultActions sendJson(MockHttpServletRequestBuilder request, Account who, String content) throws Exception {
        return send(request.contentType(MediaType.APPLICATION_JSON).content(content), who);
    }

    /** Создать пакет через API, вернуть его id. */
    String createUnit(Account who, String businessKey) throws Exception {
        MvcResult result = sendJson(post(UNITS), who, json("businessKey", businessKey, "title", "Цельная кровь"))
                .andReturn();
        assertEquals(201, result.getResponse().getStatus());
        return body(result).get("id").asText();
    }

    /** test, release или issue. Возвращает код ответа. */
    int move(Account who, String id, String verb) throws Exception {
        return send(post(UNITS + "/" + id + "/" + verb), who).andReturn().getResponse().getStatus();
    }

    int assign(Account who, String id, String recipient) throws Exception {
        return sendJson(put(UNITS + "/" + id + "/recipient"), who, json("username", recipient))
                .andReturn().getResponse().getStatus();
    }

    int historyStatus(Account who, String id) throws Exception {
        return send(get(UNITS + "/" + id + "/history"), who).andReturn().getResponse().getStatus();
    }

    String statusInTable(String id) {
        return jdbc.queryForObject("SELECT status FROM blood_unit WHERE id = ?::uuid", String.class, id);
    }

    int historyRows(String id) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM blood_unit_status_history WHERE unit_id = ?::uuid", Integer.class, id);
    }
}
