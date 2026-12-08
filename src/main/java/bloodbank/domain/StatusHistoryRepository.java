package bloodbank.domain;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** История статусов. Строки только добавляются: методов изменить или удалить здесь нет. */
public interface StatusHistoryRepository {

    void add(UUID unitId, BloodUnitStatus from, BloodUnitStatus to, String changedBy);

    /** По порядку, от первой записи к последней. */
    List<StatusChange> findByUnit(UUID unitId);

    /** Все изменения, новые сверху. user и day необязательные (null: не фильтровать). */
    List<AuditEntry> search(String user, OffsetDateTime dayStart, int page, int size);
}
