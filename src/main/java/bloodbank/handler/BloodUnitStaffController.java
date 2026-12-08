package bloodbank.handler;

import bloodbank.config.BloodUnitService;
import bloodbank.domain.BloodGroup;
import bloodbank.domain.BloodUnitStatus;
import bloodbank.domain.BloodUnitView;
import bloodbank.domain.RhFactor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/** Список пакетов для сотрудников. Права: см. SecurityConfig (правило для /api/v1/**). */
@RestController
@RequestMapping("/api/v1")
@SecurityRequirement(name = "bearerAuth")
public class BloodUnitStaffController {

    private final BloodUnitService service;

    public BloodUnitStaffController(BloodUnitService service) {
        this.service = service;
    }

    @Operation(summary = "Список пакетов с фильтрами", description = "Только сотрудники. size от 1 до 100")
    @GetMapping("/blood-units")
    public List<BloodUnitResponse> list(
            @RequestParam(name = "status", required = false) BloodUnitStatus status,
            @RequestParam(name = "bloodGroup", required = false) BloodGroup bloodGroup,
            @RequestParam(name = "rhFactor", required = false) RhFactor rhFactor,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        // границы задаём сами: огромный size не должен положить базу
        int safePage = Math.min(Math.max(page, 0), 10_000);
        int safeSize = Math.min(Math.max(size, 1), 100);
        List<BloodUnitResponse> result = new ArrayList<>();
        for (BloodUnitView view : service.search(status, bloodGroup, rhFactor, safePage, safeSize)) {
            result.add(BloodUnitResponse.from(view));
        }
        return result;
    }
}
