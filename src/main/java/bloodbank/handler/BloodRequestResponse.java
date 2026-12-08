package bloodbank.handler;

import bloodbank.domain.BloodRequest;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Заявка в ответе. */
public record BloodRequestResponse(UUID id, String username, String fullName, String bloodGroup, String rhFactor,
                                   String hospital, String comment, String status, OffsetDateTime createdAt,
                                   String decidedBy, OffsetDateTime decidedAt) {

    /** Для сотрудников: всё. */
    public static BloodRequestResponse from(BloodRequest r) {
        return build(r, r.decidedBy());
    }

    /** Для самого человека: без имени сотрудника, который решил. */
    public static BloodRequestResponse forOwner(BloodRequest r) {
        return build(r, null);
    }

    private static BloodRequestResponse build(BloodRequest r, String decidedBy) {
        return new BloodRequestResponse(r.id(), r.username(), r.fullName(), r.bloodGroup(), r.rhFactor(),
                r.hospital(), r.comment(), r.status(), r.createdAt(), decidedBy, r.decidedAt());
    }
}
