package bloodbank.handler;

import bloodbank.config.AuditService;
import bloodbank.domain.AuditEntry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** Журнал: только главврач (SecurityConfig и @PreAuthorize на сервисе). */
@RestController
@SecurityRequirement(name = "bearerAuth")
public class AuditController {

    private final AuditService service;

    public AuditController(AuditService service) {
        this.service = service;
    }

    @Operation(summary = "Журнал действий", description = "Фильтры необязательные: кто и за какой день (2026-12-08)")
    @GetMapping("/api/v1/audit")
    public List<AuditEntry> audit(
            @RequestParam(name = "user", required = false) String user,
            @RequestParam(name = "date", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "50") int size) {
        int safePage = Math.min(Math.max(page, 0), 10_000);
        int safeSize = Math.min(Math.max(size, 1), 100);
        return service.search(user, date, safePage, safeSize);
    }
}
