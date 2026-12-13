package bloodbank.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Заявка на кровь вместе с тем, кто её оставил. */
public record BloodRequest(UUID id, String username, String fullName, String bloodGroup, String rhFactor,
                           String hospital, String comment, String status, OffsetDateTime createdAt,
                           String decidedBy, OffsetDateTime decidedAt) {
}
