package bloodbank.handler;

import bloodbank.config.BloodRequestService;
import bloodbank.domain.RequestStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Заявки на кровь. Кому какой адрес можно, написано в SecurityConfig. */
@RestController
@SecurityRequirement(name = "bearerAuth")
public class BloodRequestController {

    private final BloodRequestService service;

    public BloodRequestController(BloodRequestService service) {
        this.service = service;
    }

    @Operation(summary = "Оставить заявку на кровь", description = "Роль USER, не больше 3 открытых заявок")
    @PostMapping("/api/v1/my/requests")
    @ResponseStatus(HttpStatus.CREATED)
    public BloodRequestResponse create(@Valid @RequestBody CreateBloodRequest body, Authentication authentication) {
        return BloodRequestResponse.forOwner(service.create(authentication.getName(), body.bloodGroup(),
                body.rhFactor(), body.hospital(), body.comment()));
    }

    @Operation(summary = "Мои заявки")
    @GetMapping("/api/v1/my/requests")
    public List<BloodRequestResponse> mine(Authentication authentication) {
        return service.mine(authentication.getName()).stream().map(BloodRequestResponse::forOwner).toList();
    }

    @Operation(summary = "Все заявки", description = "Для сотрудников, последние 100")
    @GetMapping("/api/v1/requests")
    public List<BloodRequestResponse> all() {
        return service.all().stream().map(BloodRequestResponse::from).toList();
    }

    @Operation(summary = "Одобрить заявку", description = "Только главврач")
    @PostMapping("/api/v1/requests/{id}/approve")
    public BloodRequestResponse approve(@PathVariable("id") UUID id, Authentication authentication) {
        return BloodRequestResponse.from(service.decide(id, RequestStatus.APPROVED, authentication.getName()));
    }

    @Operation(summary = "Отклонить заявку", description = "Только главврач")
    @PostMapping("/api/v1/requests/{id}/reject")
    public BloodRequestResponse reject(@PathVariable("id") UUID id, Authentication authentication) {
        return BloodRequestResponse.from(service.decide(id, RequestStatus.REJECTED, authentication.getName()));
    }
}
