package bloodbank.handler;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Что присылает клиент на вход. Пароль виден только в этом одном запросе:
 * в ответ, в токен и в лог он не попадает. Проверки живут здесь, в handler.
 * Длина ограничена, чтобы никто не мог слать мегабайты вместо имени или пароля.
 */
public record LoginRequest(
        @Schema(description = "Имя пользователя", example = "aidar")
        @NotBlank(message = "must not be blank")
        @Size(max = 64, message = "size must be between 0 and 64") String username,
        @Schema(description = "Пароль")
        @NotBlank(message = "must not be blank")
        @Size(max = 200, message = "size must be between 0 and 200") String password) {
}
