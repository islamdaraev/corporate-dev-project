package bloodbank.handler;

import bloodbank.domain.StatusChange;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * Одна строка истории в ответе. Время всегда по Казахстану (+05:00).
 * changedBy получают только сотрудники: для USER этого поля в JSON нет вообще.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record StatusChangeResponse(String from, String to, OffsetDateTime changedAt,
                                   String changedBy, boolean migrated) {

    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");

    public static StatusChangeResponse from(StatusChange change, boolean showName) {
        return new StatusChangeResponse(
                change.from() == null ? null : change.from().name(),
                change.to().name(),
                change.changedAt().atZoneSameInstant(ALMATY).toOffsetDateTime(),
                showName ? change.changedBy() : null,
                change.migrated());
    }
}
