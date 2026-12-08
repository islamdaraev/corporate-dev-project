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
        String password,
        @Schema(description = "ФИО, необязательно")
        String fullName,
        @Schema(description = "ИИН: 12 цифр, необязательно, не повторяется", example = "000000000123")
        String iin,
        @Schema(description = "Телефон, необязательно", example = "+77000000000")
        String phone,
        @Schema(description = "Почта, необязательно, не повторяется", example = "aidar@example.com")
        String email) {
}
