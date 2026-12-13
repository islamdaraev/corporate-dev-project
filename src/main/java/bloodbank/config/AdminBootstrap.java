package bloodbank.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Первый главврач. При запуске, если в базе нет ни одного главврача, создаёт его из настроек
 * CSS_ADMIN_USERNAME и CSS_ADMIN_PASSWORD (они только в secrets.properties или в переменных окружения).
 * Пароля по умолчанию нет. Повторный запуск ничего не меняет.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserService users;
    private final String username;
    private final String password;

    public AdminBootstrap(UserService users,
                          @Value("${app.admin.username:}") String username,
                          @Value("${app.admin.password:}") String password) {
        this.users = users;
        this.username = username;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        createFirstChief();
    }

    void createFirstChief() {
        if (users.chiefExists()) {
            return;
        }
        if (username.isBlank() || password.isBlank()) {
            log.warn("главврача нет, а CSS_ADMIN_USERNAME и CSS_ADMIN_PASSWORD не заданы: никого не создаём");
            return;
        }
        try {
            users.createFirstChief(username, password);
        } catch (RuntimeException ex) {
            // имя занято или не по правилам. Пароль в лог не пишем
            log.warn("первый главврач не создан: {}", ex.getMessage());
        }
    }
}
