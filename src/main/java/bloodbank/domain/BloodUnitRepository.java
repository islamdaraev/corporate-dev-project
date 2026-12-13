package bloodbank.domain;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Что нужно сервису от хранилища. Как это сделано (JPA, SQL) — не забота domain.
 * ACID: D — Durability (после commit строка остаётся в базе)
 * и C — Consistency (UNIQUE не даёт записать один номер дважды).
 *
 * Все изменения идут одной командой с условием по статусу и возвращают число изменённых строк:
 * 0 значит, что статус уже не тот, и ничего не затёрто.
 */
public interface BloodUnitRepository {

    /**
     * Записывает пакет и сразу отправляет его в базу (flush).
     * bloodGroup и rhFactor необязательные: передаём слова группы и резуса или null.
     * Если пакет с таким номером уже есть, база откажет, и ошибка уйдёт наверх:
     * BloodUnitService превратит её в DuplicateBloodUnit.
     */
    void insert(UUID id, String businessKey, String status, String title, String bloodGroup, String rhFactor);

    int count(String businessKey);

    /**
     * Находит пакет по id (UUID, а не по человеческому номеру).
     * Пустой Optional значит, что такой строки нет. Сущность наружу не отдаём: только BloodUnitView.
     */
    Optional<BloodUnitView> findById(UUID id);

    /** Меняет статус, только если сейчас он равен from. */
    int updateStatus(UUID id, String from, String to);

    /** Пакеты, назначенные этому пользователю, новые сверху. */
    List<BloodUnitView> findByRecipient(String username);

    /** Назначает получателя, только пока пакет не выдан и не списан. */
    int assignRecipient(UUID id, String username, String assignedBy);

    boolean hasUnitsOfRecipient(String username);

    /** Сколько пакетов в каждом статусе. Статусов, где пакетов нет, в ответе нет. */
    Map<String, Long> countByStatus();

    /** Сколько годных к выдаче пакетов каждой группы. Ключ вида A_POSITIVE. */
    Map<String, Long> countReleasedByGroup();

    /** Меняет название, группу и резус, только в статусах COLLECTED и TESTED. */
    int updateDescription(UUID id, String title, String bloodGroup, String rhFactor);

    /** Удаляет пакет, только в статусе COLLECTED. История уходит вместе с ним (каскад в базе). */
    int deleteCollected(UUID id);

    /** Список для сотрудников. Фильтры необязательные (null: не фильтровать). page с нуля, size штук на странице. */
    List<BloodUnitView> search(String status, String bloodGroup, String rhFactor, int page, int size);
}
