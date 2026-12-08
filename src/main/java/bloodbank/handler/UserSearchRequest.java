package bloodbank.handler;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Что ищем: ИИН, почта или имя. В теле запроса, а не в адресе: адреса остаются в логах и истории. */
public record UserSearchRequest(@NotBlank @Size(max = 100) String query) {
}
