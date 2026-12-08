package bloodbank.persistence;

import bloodbank.domain.BloodGroup;
import bloodbank.domain.BloodUnitId;
import bloodbank.domain.BloodUnitNumber;
import bloodbank.domain.BloodUnitRepository;
import bloodbank.domain.BloodUnitStatus;
import bloodbank.domain.BloodUnitView;
import bloodbank.domain.RhFactor;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Только работа с базой через JPA. Значения в запросы подставляются параметрами, а не склейкой текста.
 */
@Repository
public class BloodUnitJpa implements BloodUnitRepository {

    // пакет вместе с именем получателя. left join: пакет без получателя тоже находится
    private static final String SELECT =
            "select b.id, b.businessKey, b.status, b.title, b.bloodGroup, b.rhFactor, u.username "
                    + "from BloodUnitEntity b left join AppUserEntity u on u.id = b.recipientId ";

    private final EntityManager em;

    public BloodUnitJpa(EntityManager em) {
        this.em = em;
    }

    @Override
    public void insert(UUID id, String businessKey, String status, String title,
                       String bloodGroup, String rhFactor) {
        em.persist(new BloodUnitEntity(id, businessKey, status, title, bloodGroup, rhFactor));
        // persist только запоминает строку, INSERT уходит в базу на flush.
        // Без flush ошибка про дубликат вылетела бы позже, уже после catch в сервисе.
        em.flush();
    }

    @Override
    public int count(String businessKey) {
        Long n = em.createQuery(
                        "select count(b) from BloodUnitEntity b where b.businessKey = :key", Long.class)
                .setParameter("key", businessKey)
                .getSingleResult();
        return n.intValue();
    }

    /** Одна команда UPDATE: статус меняется, только если в строке ещё стоит старый статус. */
    @Override
    public int updateStatus(UUID id, String from, String to) {
        return em.createQuery(
                        "update BloodUnitEntity b set b.status = :to where b.id = :id and b.status = :from")
                .setParameter("to", to)
                .setParameter("id", id)
                .setParameter("from", from)
                .executeUpdate();
    }

    /** Читает пакет по id. Пустой Optional значит, что такой строки нет. */
    @Override
    public Optional<BloodUnitView> findById(UUID id) {
        List<Object[]> rows = em.createQuery(SELECT + "where b.id = :id", Object[].class)
                .setParameter("id", id)
                .getResultList();
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(toView(rows.get(0)));
    }

    /** Только пакеты этого получателя: чужие отсекает сам запрос к базе, а не страница. */
    @Override
    public List<BloodUnitView> findByRecipient(String username) {
        List<Object[]> rows = em.createQuery(
                        SELECT + "where u.username = :name order by b.createdAt desc, b.businessKey desc",
                        Object[].class)
                .setParameter("name", username)
                .getResultList();
        List<BloodUnitView> result = new ArrayList<>();
        for (Object[] row : rows) {
            result.add(toView(row));
        }
        return result;
    }

    @Override
    public int assignRecipient(UUID id, String username, String assignedBy) {
        UUID userId = em.createQuery("select u.id from AppUserEntity u where u.username = :name", UUID.class)
                .setParameter("name", username)
                .getSingleResult();
        return em.createQuery(
                        "update BloodUnitEntity b set b.recipientId = :user, b.recipientAssignedBy = :by, "
                                + "b.recipientAssignedAt = :at "
                                + "where b.id = :id and b.status not in ('ISSUED', 'DISCARDED')")
                .setParameter("user", userId)
                .setParameter("by", assignedBy)
                .setParameter("at", OffsetDateTime.now())
                .setParameter("id", id)
                .executeUpdate();
    }

    @Override
    public boolean hasUnitsOfRecipient(String username) {
        Long n = em.createQuery(
                        "select count(b) from BloodUnitEntity b join AppUserEntity u on u.id = b.recipientId "
                                + "where u.username = :name", Long.class)
                .setParameter("name", username)
                .getSingleResult();
        return n > 0;
    }

    /** Считает сама база (group by), пакеты в память не загружаются. */
    @Override
    public Map<String, Long> countByStatus() {
        List<Object[]> rows = em.createQuery(
                        "select b.status, count(b) from BloodUnitEntity b group by b.status order by b.status",
                        Object[].class)
                .getResultList();
        Map<String, Long> result = new LinkedHashMap<>();
        for (Object[] row : rows) {
            result.put((String) row[0], (Long) row[1]);
        }
        return result;
    }

    @Override
    public Map<String, Long> countReleasedByGroup() {
        List<Object[]> rows = em.createQuery(
                        "select b.bloodGroup, b.rhFactor, count(b) from BloodUnitEntity b "
                                + "where b.status = 'RELEASED' and b.bloodGroup is not null and b.rhFactor is not null "
                                + "group by b.bloodGroup, b.rhFactor",
                        Object[].class)
                .getResultList();
        Map<String, Long> result = new LinkedHashMap<>();
        for (Object[] row : rows) {
            result.put(row[0] + "_" + row[1], (Long) row[2]);
        }
        return result;
    }

    @Override
    public int updateDescription(UUID id, String title, String bloodGroup, String rhFactor) {
        return em.createQuery(
                        "update BloodUnitEntity b set b.title = :title, b.bloodGroup = :bloodGroup, "
                                + "b.rhFactor = :rhFactor "
                                + "where b.id = :id and b.status in ('COLLECTED', 'TESTED')")
                .setParameter("title", title)
                .setParameter("bloodGroup", bloodGroup)
                .setParameter("rhFactor", rhFactor)
                .setParameter("id", id)
                .executeUpdate();
    }

    @Override
    public int deleteCollected(UUID id) {
        return em.createQuery("delete from BloodUnitEntity b where b.id = :id and b.status = 'COLLECTED'")
                .setParameter("id", id)
                .executeUpdate();
    }

    @Override
    public List<BloodUnitView> search(String status, String bloodGroup, String rhFactor, int page, int size) {
        // куски запроса фиксированные, а значения подставляются параметрами: SQL-инъекции нет
        StringBuilder jpql = new StringBuilder(SELECT).append("where 1 = 1 ");
        if (status != null) {
            jpql.append("and b.status = :status ");
        }
        if (bloodGroup != null) {
            jpql.append("and b.bloodGroup = :bloodGroup ");
        }
        if (rhFactor != null) {
            jpql.append("and b.rhFactor = :rhFactor ");
        }
        jpql.append("order by b.createdAt desc, b.businessKey desc");

        var query = em.createQuery(jpql.toString(), Object[].class);
        if (status != null) {
            query.setParameter("status", status);
        }
        if (bloodGroup != null) {
            query.setParameter("bloodGroup", bloodGroup);
        }
        if (rhFactor != null) {
            query.setParameter("rhFactor", rhFactor);
        }
        query.setFirstResult(page * size);
        query.setMaxResults(size);

        List<BloodUnitView> result = new ArrayList<>();
        for (Object[] row : query.getResultList()) {
            result.add(toView(row));
        }
        return result;
    }

    private static BloodUnitView toView(Object[] row) {
        return new BloodUnitView(
                new BloodUnitId(row[0].toString()),
                new BloodUnitNumber((String) row[1]),
                BloodUnitStatus.valueOf((String) row[2]),
                (String) row[3],
                row[4] == null ? null : BloodGroup.valueOf((String) row[4]),
                row[5] == null ? null : RhFactor.valueOf((String) row[5]),
                (String) row[6]);
    }
}
