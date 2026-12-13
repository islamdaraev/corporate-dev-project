package bloodbank.handler;

import bloodbank.config.BloodUnitService;
import bloodbank.domain.BloodUnitId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/** Списание пакета и статистика. Права: см. SecurityConfig. */
@RestController
@RequestMapping("/api/v1")
@SecurityRequirement(name = "bearerAuth")
public class BloodUnitAdminController {

    private final BloodUnitService service;

    public BloodUnitAdminController(BloodUnitService service) {
        this.service = service;
    }

    @Operation(summary = "Списать пакет",
            description = "Только сотрудники, нужна причина. Выданный или уже списанный пакет: 409")
    @PostMapping("/blood-units/{id}/discard")
    public BloodUnitResponse discard(@PathVariable("id") UUID id,
                                     @Valid @RequestBody DiscardRequest body,
                                     Authentication authentication) {
        return BloodUnitResponse.from(
                service.discard(new BloodUnitId(id.toString()), body.reason(), authentication.getName()));
    }

    @Operation(summary = "Сколько пакетов в каждом статусе", description = "Только CHIEF_PHYSICIAN")
    @GetMapping("/stats")
    public Map<String, Long> stats() {
        return service.stats();
    }

    @Operation(summary = "Запас годной крови по группам", description = "Только CHIEF_PHYSICIAN")
    @GetMapping("/stats/stock")
    public Map<String, Long> stock() {
        return service.stock();
    }
}
