package bloodbank.handler;

import bloodbank.domain.BloodGroup;
import bloodbank.domain.RhFactor;
import jakarta.validation.constraints.Size;

/**
 * PATCH: только то, что меняем. Непереданное и null остаётся как было.
 * Полей status, businessKey и recipient здесь нет: присланные в теле, они просто не читаются.
 */
public record PatchBloodUnit(
        @Size(max = 120, message = "size must be between 0 and 120") String title,
        BloodGroup bloodGroup,
        RhFactor rhFactor) {
}
