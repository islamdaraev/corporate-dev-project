package bloodbank.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Проверяет настройки с секретами в самом начале запуска. Если значение не задано, приложение падает
 * и называет, чего не хватает. Без этой проверки забытый пароль базы выглядел бы как "неверный пароль".
 */
@Configuration
public class RequiredSettings {

    @Bean
    static BeanFactoryPostProcessor checkSecretSettings(Environment environment) {
        return factory -> {
            // getProperty бросит "Could not resolve placeholder 'CSS_...'", если значения нигде нет
            environment.getProperty("spring.datasource.password");
            environment.getProperty("app.jwt.secret");
        };
    }
}
