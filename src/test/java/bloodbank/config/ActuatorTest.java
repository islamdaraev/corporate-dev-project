package bloodbank.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Из actuator без токена открыт только /actuator/health (строка таблицы прав).
 * info и остальное закрыто цепочкой фильтров: 401. А env, heapdump и metrics не опубликованы совсем: 404 (лаба 6).
 */
@SpringBootTest(classes = Application.class)
@AutoConfigureMockMvc
class ActuatorTest {

    @Autowired
    MockMvc mvc;

    @Test
    void healthIsUp() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void infoIsClosedWithoutToken() throws Exception {
        mvc.perform(get("/actuator/info"))
                .andExpect(status().isUnauthorized());
    }

    /** Лаба 6: опасные адреса не опубликованы, их просто нет. Это 404, а не 401: ответ одинаков для всех. */
    @Test
    void envHeapdumpAndMetricsAreNotAvailable() throws Exception {
        mvc.perform(get("/actuator/env")).andExpect(status().isNotFound());
        mvc.perform(get("/actuator/heapdump")).andExpect(status().isNotFound());
        mvc.perform(get("/actuator/metrics")).andExpect(status().isNotFound());
    }

    @Test
    void subPathsOfTheHiddenEndpointsAreNotAvailableToo() throws Exception {
        mvc.perform(get("/actuator/env/spring.datasource.password")).andExpect(status().isNotFound());
        mvc.perform(get("/actuator/metrics/jvm.memory.used")).andExpect(status().isNotFound());
    }

    @Test
    void otherUnpublishedEndpointsStayClosedWith401() throws Exception {
        mvc.perform(get("/actuator/beans")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/configprops")).andExpect(status().isUnauthorized());
    }
}
