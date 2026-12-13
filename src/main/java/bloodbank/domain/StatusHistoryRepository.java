package bloodbank.domain;

import java.util.List;
import java.util.UUID;

/** История статусов. Строки только добавляются: методов изменить или удалить здесь нет. */
public interface StatusHistoryRepository {

    void add(UUID unitId, BloodUnitStatus from, BloodUnitStatus to, String changedBy);

    /** По порядку, от первой записи к последней. */
    List<StatusChange> findByUnit(UUID unitId);
}
