package bloodbank.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Одна строка таблицы blood_request (V7). */
@Entity
@Table(name = "blood_request")
public class BloodRequestEntity {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "blood_group", nullable = false)
    private String bloodGroup;

    @Column(name = "rh_factor", nullable = false)
    private String rhFactor;

    @Column(nullable = false)
    private String hospital;

    private String comment;

    @Column(nullable = false)
    private String status;

    // время ставит база (DEFAULT now())
    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "decided_by")
    private String decidedBy;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

    protected BloodRequestEntity() {
    }

    public BloodRequestEntity(UUID id, UUID userId, String bloodGroup, String rhFactor, String hospital,
                              String comment, String status) {
        this.id = id;
        this.userId = userId;
        this.bloodGroup = bloodGroup;
        this.rhFactor = rhFactor;
        this.hospital = hospital;
        this.comment = comment;
        this.status = status;
    }
}
