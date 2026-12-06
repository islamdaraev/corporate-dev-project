package bloodbank.handler;

import bloodbank.domain.BloodGroup;
import bloodbank.domain.RhFactor;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * PUT: описание пакета целиком. Чего не прислали (группа, резус), то очищается.
 * Полей status, businessKey и recipient здесь нет, поэтому через PUT их изменить нельзя.
 */
public record ReplaceBloodUnit(
        @NotBlank(message = "must not be blank")
        @Size(max = 120, message = "size must be between 0 and 120") String title,
        BloodGroup bloodGroup,
        RhFactor rhFactor) {
}
