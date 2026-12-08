package bloodbank.handler;

import bloodbank.domain.BloodGroup;
import bloodbank.domain.RhFactor;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Тело новой заявки. Кто её оставил, здесь не пишется: это берётся из токена. */
public record CreateBloodRequest(@NotNull BloodGroup bloodGroup,
                                 @NotNull RhFactor rhFactor,
                                 @NotBlank @Size(max = 100) String hospital,
                                 @Size(max = 300) String comment) {
}
