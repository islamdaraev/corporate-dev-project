package bloodbank.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Одна строка истории статусов (V5). Время и пометку о переносе ставит база. */
@Entity
@Table(name = "blood_unit_status_history")
public class StatusHistoryEntity {

    // номер строки выдаёт база по порядку, по нему история и сортируется
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "unit_id", nullable = false, updatable = false)
    private UUID unitId;

    @Column(name = "from_status", updatable = false)
    private String fromStatus;

    @Column(name = "to_status", nullable = false, updatable = false)
    private String toStatus;

    @Column(name = "changed_at", insertable = false, updatable = false)
    private OffsetDateTime changedAt;

    @Column(name = "changed_by", updatable = false)
    private String changedBy;

    @Column(insertable = false, updatable = false)
    private boolean migrated;

    protected StatusHistoryEntity() {
    }

    public StatusHistoryEntity(UUID unitId, String fromStatus, String toStatus, String changedBy) {
        this.unitId = unitId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.changedBy = changedBy;
    }
}
