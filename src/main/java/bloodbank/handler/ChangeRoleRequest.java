package bloodbank.handler;

import bloodbank.domain.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/** Какую роль дать пользователю: USER или LAB_TECHNICIAN. */
public record ChangeRoleRequest(
        @Schema(example = "LAB_TECHNICIAN")
        @NotNull(message = "must not be null") Role role) {
}
