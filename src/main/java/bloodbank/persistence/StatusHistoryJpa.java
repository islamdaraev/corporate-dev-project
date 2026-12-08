package bloodbank.persistence;

import bloodbank.domain.AuditEntry;
import bloodbank.domain.BloodUnitStatus;
import bloodbank.domain.StatusChange;
import bloodbank.domain.StatusHistoryRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** История статусов в базе: только добавить строку и прочитать. */
@Repository
public class StatusHistoryJpa implements StatusHistoryRepository {

    private final EntityManager em;

    public StatusHistoryJpa(EntityManager em) {
        this.em = em;
    }

    @Override
    public void add(UUID unitId, BloodUnitStatus from, BloodUnitStatus to, String changedBy) {
        em.persist(new StatusHistoryEntity(unitId, from == null ? null : from.name(), to.name(), changedBy));
    }

    @Override
    public List<StatusChange> findByUnit(UUID unitId) {
        List<Object[]> rows = em.createQuery(
                        "select h.fromStatus, h.toStatus, h.changedAt, h.changedBy, h.migrated "
                                + "from StatusHistoryEntity h where h.unitId = :unit order by h.id",
                        Object[].class)
                .setParameter("unit", unitId)
                .getResultList();
        List<StatusChange> result = new ArrayList<>();
        for (Object[] row : rows) {
            result.add(new StatusChange(
                    row[0] == null ? null : BloodUnitStatus.valueOf((String) row[0]),
                    BloodUnitStatus.valueOf((String) row[1]),
                    (OffsetDateTime) row[2],
                    (String) row[3],
                    (Boolean) row[4]));
        }
        return result;
    }

    @Override
    public List<AuditEntry> search(String user, OffsetDateTime dayStart, int page, int size) {
        // куски запроса фиксированные, значения только параметрами
        StringBuilder jpql = new StringBuilder("select new bloodbank.domain.AuditEntry(h.changedAt, h.changedBy, "
                + "b.businessKey, h.fromStatus, h.toStatus, h.migrated) "
                + "from StatusHistoryEntity h, BloodUnitEntity b where b.id = h.unitId ");
        if (user != null) {
            jpql.append("and h.changedBy = :user ");
        }
        if (dayStart != null) {
            jpql.append("and h.changedAt >= :start and h.changedAt < :end ");
        }
        jpql.append("order by h.id desc");

        var query = em.createQuery(jpql.toString(), AuditEntry.class);
        if (user != null) {
            query.setParameter("user", user);
        }
        if (dayStart != null) {
            query.setParameter("start", dayStart);
            query.setParameter("end", dayStart.plusDays(1));
        }
        return query.setFirstResult(page * size).setMaxResults(size).getResultList();
    }
}
