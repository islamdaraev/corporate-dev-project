package bloodbank.domain;

import java.time.OffsetDateTime;

/** Строка журнала: кто, когда и какой пакет перевёл в какой статус. */
public record AuditEntry(OffsetDateTime changedAt, String changedBy, String businessKey,
                         String from, String to, boolean migrated) {
}
