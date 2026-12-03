package bloodbank.domain;

import java.time.OffsetDateTime;

/**
 * Одна строка истории: из какого статуса, в какой, когда и кто.
 * from пустой при создании пакета. changedBy пустой только у строк, перенесённых при обновлении базы.
 */
public record StatusChange(BloodUnitStatus from, BloodUnitStatus to, OffsetDateTime changedAt,
                           String changedBy, boolean migrated) {
}
