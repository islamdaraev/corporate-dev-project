package bloodbank.handler;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Регистрация. Поля role здесь нет: что бы клиент ни прислал, роль будет USER.
 * Правила имени и пароля проверяет UserService. Здесь аннотаций проверки нет нарочно:
 * так ограничитель попыток считает каждый запрос, и неудачный тоже.
 */
public record RegisterRequest(
        @Schema(description = "Имя: 3-32 латинские буквы, цифры, точка, дефис, подчёркивание", example = "aidar")
        String username,
        @Schema(description = "Пароль: от 8 символов, не длиннее 72 байт, не равен имени")
        String password) {
}
