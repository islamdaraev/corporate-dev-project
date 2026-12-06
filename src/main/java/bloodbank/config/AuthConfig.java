package bloodbank.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;

/**
 * Как проверяются пароли. Пользователей в коде нет: они в таблице app_user (DbUserDetailsService).
 */
@Configuration
public class AuthConfig {

    /** BCrypt: пароль превращается в хэш, обратно из хэша пароль не достать. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /** "Проверь имя и пароль": находит пользователя в таблице и сравнивает хэши. */
    @Bean
    AuthenticationManager authenticationManager(UserDetailsService users, PasswordEncoder encoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(users);
        provider.setPasswordEncoder(encoder);
        return new ProviderManager(provider);
    }

    /** Часы для ограничителя попыток. Отдельный бин, чтобы тест мог подставить свои и "подвинуть время". */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
