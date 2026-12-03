package bloodbank.handler;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Кому назначить пакет. Это имя ПОЛУЧАТЕЛЯ; кто назначает, сервер берёт из токена. */
public record AssignRecipientRequest(
        @Schema(description = "Имя пользователя с ролью USER", example = "aidar")
        @NotBlank(message = "must not be blank")
        @Size(max = 32, message = "size must be between 0 and 32") String username) {
}
