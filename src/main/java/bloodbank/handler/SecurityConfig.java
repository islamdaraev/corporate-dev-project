package bloodbank.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

/**
 * Цепочка фильтров: стоит перед контроллером и проверяет каждый запрос.
 * Правила идут сверху вниз, срабатывает ПЕРВОЕ подходящее. Порядок как в таблице README.
 * Узкое правило (выдача пакета) обязано стоять выше широкого /api/v1/**, иначе лаборант получит 200.
 */
@Configuration
@EnableMethodSecurity // включает @PreAuthorize на методах сервиса (второй замок)
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http, ObjectMapper mapper) throws Exception {
        SecurityErrors errors = new SecurityErrors(mapper);

        return http
                .authorizeHttpRequests(rules -> rules
                        // 1. регистрация и вход: сюда приходят за токеном, токена ещё нет
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login").permitAll()
                        // 2. проверка "жив ли сервис"
                        .requestMatchers("/actuator/health").permitAll()
                        // 2а. опасные actuator-адреса мы НЕ публикуем (exposure: health,info), поэтому их просто нет: ответ 404.
                        // Без этой строки их закрыл бы 401, а лаба хочет именно 404 ("такого адреса нет").
                        // Это безопасно только пока они не опубликованы: ActuatorTest следит, что ответ остаётся 404.
                        .requestMatchers("/actuator/env/**", "/actuator/heapdump/**", "/actuator/metrics/**").permitAll()
                        // 3. наша страница входа и её css и js (только эти адреса, /api сюда не попадает)
                        .requestMatchers("/", "/index.html", "/favicon.ico", "/*.css", "/*.js",
                                "/css/**", "/js/**").permitAll()
                        // 4. Swagger: описание API открыто без токена
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        // 5. только главврач: выдать, назначить получателя, удалить, пользователи, статистика,
                        // журнал, решить заявку
                        .requestMatchers(HttpMethod.POST, "/api/v1/blood-units/*/issue").hasRole("CHIEF_PHYSICIAN")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/blood-units/*/recipient").hasRole("CHIEF_PHYSICIAN")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/blood-units/*").hasRole("CHIEF_PHYSICIAN")
                        .requestMatchers("/api/v1/users/**").hasRole("CHIEF_PHYSICIAN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/stats", "/api/v1/stats/stock", "/api/v1/audit")
                        .hasRole("CHIEF_PHYSICIAN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/requests/*/approve", "/api/v1/requests/*/reject")
                        .hasRole("CHIEF_PHYSICIAN")
                        // 6. "моё": только USER. Пакеты, данные из регистрации и заявки на кровь
                        .requestMatchers(HttpMethod.GET, "/api/v1/my/blood-units", "/api/v1/my/profile",
                                "/api/v1/my/requests").hasRole("USER")
                        .requestMatchers(HttpMethod.POST, "/api/v1/my/requests").hasRole("USER")
                        // 7. история и "кто я": любой вошедший. Чей пакет, проверяет сервис (владелец)
                        .requestMatchers(HttpMethod.GET, "/api/v1/blood-units/*/history")
                        .hasAnyRole("USER", "LAB_TECHNICIAN", "CHIEF_PHYSICIAN")
                        .requestMatchers("/api/me").hasAnyRole("USER", "LAB_TECHNICIAN", "CHIEF_PHYSICIAN")
                        // 8. всё остальное API: только сотрудники. Зарегистрированный USER получит 403
                        .requestMatchers("/api/v1/**").hasAnyRole("LAB_TECHNICIAN", "CHIEF_PHYSICIAN")
                        // 9. всё, что не перечислено выше, запрещено
                        .anyRequest().denyAll())
                // каждый запрос должен принести Authorization: Bearer <токен>, проверяет его JwtDecoder
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(rolesFromToken()))
                        .authenticationEntryPoint(errors)
                        .accessDeniedHandler(errors))
                // без кук и сессий: токен приходит в заголовке, поэтому CSRF не нужен
                .csrf(csrf -> csrf.disable())
                // защитные заголовки в каждом ответе. Браузер берёт скрипты и стили только с нашего сайта
                // (CSP), не даёт вставить страницу в чужой iframe и не сообщает другим сайтам наш адрес
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; "
                                        + "base-uri 'self'; form-action 'self'; frame-ancestors 'none'"))
                        .referrerPolicy(ref -> ref.policy(ReferrerPolicy.NO_REFERRER)))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
    }

    /**
     * Говорим Spring, где в токене роли: в поле "roles", и к каждой добавить ROLE_.
     * Без этого hasRole("CHIEF_PHYSICIAN") не нашёл бы роль и главврач получил бы 403.
     */
    private JwtAuthenticationConverter rolesFromToken() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }
}
