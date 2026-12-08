package bloodbank.handler;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Тело запроса на списание: причина обязательна и не длиннее 200 символов. */
public record DiscardRequest(@NotBlank @Size(max = 200) String reason) {
}
