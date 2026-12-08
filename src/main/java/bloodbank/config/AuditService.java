package bloodbank.config;

import bloodbank.domain.AuditEntry;
import bloodbank.domain.StatusHistoryRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/** Журнал действий над пакетами. Читает ту же таблицу истории, что и карточка пакета. */
@Service
public class AuditService {

    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");

    private final StatusHistoryRepository history;

    public AuditService(StatusHistoryRepository history) {
        this.history = history;
    }

    @PreAuthorize("hasRole('CHIEF_PHYSICIAN')")
    public List<AuditEntry> search(String user, LocalDate day, int page, int size) {
        String name = user == null || user.isBlank() ? null : UserService.normalize(user.trim());
        // "за 8 декабря" это сутки по времени Казахстана
        OffsetDateTime start = day == null ? null : day.atStartOfDay(ALMATY).toOffsetDateTime();
        return history.search(name, start, page, size);
    }
}
