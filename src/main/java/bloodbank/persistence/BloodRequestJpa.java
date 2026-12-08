package bloodbank.persistence;

import bloodbank.domain.BloodGroup;
import bloodbank.domain.BloodRequest;
import bloodbank.domain.BloodRequestRepository;
import bloodbank.domain.RequestStatus;
import bloodbank.domain.RhFactor;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Заявки в базе. Всё от клиента приходит параметрами запроса. */
@Repository
public class BloodRequestJpa implements BloodRequestRepository {

    private static final String SELECT = "select new bloodbank.domain.BloodRequest(r.id, u.username, u.fullName, "
            + "r.bloodGroup, r.rhFactor, r.hospital, r.comment, r.status, r.createdAt, r.decidedBy, r.decidedAt) "
            + "from BloodRequestEntity r, AppUserEntity u where u.id = r.userId";
    private static final String NEWEST_FIRST = " order by r.createdAt desc";

    private final EntityManager em;

    public BloodRequestJpa(EntityManager em) {
        this.em = em;
    }

    @Override
    public void add(UUID id, UUID userId, BloodGroup group, RhFactor rh, String hospital, String comment) {
        em.persist(new BloodRequestEntity(id, userId, group.name(), rh.name(), hospital, comment,
                RequestStatus.NEW.name()));
        em.flush();
    }

    @Override
    public Optional<BloodRequest> find(UUID id) {
        return em.createQuery(SELECT + " and r.id = :id", BloodRequest.class)
                .setParameter("id", id)
                .getResultList().stream().findFirst();
    }

    @Override
    public List<BloodRequest> findByUsername(String username) {
        return em.createQuery(SELECT + " and u.username = :name" + NEWEST_FIRST, BloodRequest.class)
                .setParameter("name", username)
                .getResultList();
    }

    @Override
    public List<BloodRequest> findAll(int limit) {
        return em.createQuery(SELECT + NEWEST_FIRST, BloodRequest.class)
                .setMaxResults(limit)
                .getResultList();
    }

    @Override
    public long countNew(UUID userId) {
        return em.createQuery("select count(r) from BloodRequestEntity r where r.userId = :user and r.status = :status",
                        Long.class)
                .setParameter("user", userId)
                .setParameter("status", RequestStatus.NEW.name())
                .getSingleResult();
    }

    @Override
    public boolean decide(UUID id, RequestStatus status, String actor) {
        // условие status = NEW прямо в запросе: из двух одновременных решений пройдёт только одно
        int changed = em.createQuery("update BloodRequestEntity r set r.status = :status, r.decidedBy = :actor, "
                        + "r.decidedAt = :now where r.id = :id and r.status = :open")
                .setParameter("status", status.name())
                .setParameter("actor", actor)
                .setParameter("now", OffsetDateTime.now())
                .setParameter("id", id)
                .setParameter("open", RequestStatus.NEW.name())
                .executeUpdate();
        return changed == 1;
    }
}
