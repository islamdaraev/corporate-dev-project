package bloodbank.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Первый главврач из настроек: без пароля по умолчанию и без повышения занятого имени. */
class AdminBootstrapTest extends ApiTestSupport {

    private int chiefs() {
        return jdbc.queryForObject("SELECT count(*) FROM app_user WHERE role = 'CHIEF_PHYSICIAN'", Integer.class);
    }

    @Test
    void theFirstChiefIsCreatedOnceAndASecondStartChangesNothing() throws Exception {
        String password = randomPassword();

        new AdminBootstrap(userService, "boss", password).createFirstChief();
        new AdminBootstrap(userService, "second", randomPassword()).createFirstChief();
        new AdminBootstrap(userService, "boss", randomPassword()).createFirstChief();

        assertEquals(1, chiefs());
        // пароль остался первым
        assertEquals(200, loginRequest("boss", password).getResponse().getStatus());
    }

    @Test
    void withoutSettingsNobodyIsCreated() {
        new AdminBootstrap(userService, "", "").createFirstChief();
        new AdminBootstrap(userService, "boss", "").createFirstChief();

        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM app_user", Integer.class));
    }

    @Test
    void anOccupiedNameIsNotPromotedAndKeepsItsPassword() throws Exception {
        // посторонний успел зарегистрировать имя администратора раньше
        Account stranger = user("boss");

        new AdminBootstrap(userService, "boss", randomPassword()).createFirstChief();

        assertEquals(0, chiefs());
        assertEquals(200, loginRequest("boss", stranger.password()).getResponse().getStatus());
    }
}
