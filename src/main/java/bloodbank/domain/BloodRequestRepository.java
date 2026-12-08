package bloodbank.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Что нужно сервису заявок от хранилища. */
public interface BloodRequestRepository {

    void add(UUID id, UUID userId, BloodGroup group, RhFactor rh, String hospital, String comment);

    Optional<BloodRequest> find(UUID id);

    /** Заявки одного человека, новые сверху. */
    List<BloodRequest> findByUsername(String username);

    /** Все заявки, новые сверху, не больше limit. */
    List<BloodRequest> findAll(int limit);

    long countNew(UUID userId);

    /** Меняет только заявку в статусе NEW. false: такой нет или решение уже принято. */
    boolean decide(UUID id, RequestStatus status, String actor);
}
