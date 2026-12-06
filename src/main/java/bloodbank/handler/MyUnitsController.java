package bloodbank.handler;

import bloodbank.config.BloodUnitService;
import bloodbank.domain.BloodUnitView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/** "Мои пакеты" для USER. Чьи пакеты показать, решает имя из токена: параметра с именем в запросе нет. */
@RestController
@SecurityRequirement(name = "bearerAuth")
public class MyUnitsController {

    private final BloodUnitService service;

    public MyUnitsController(BloodUnitService service) {
        this.service = service;
    }

    @Operation(summary = "Мои пакеты", description = "Только для роли USER: пакеты, назначенные тому, кто вошёл")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Список, может быть пустым"),
            @ApiResponse(responseCode = "401", description = "Токена нет, он битый или просрочен"),
            @ApiResponse(responseCode = "403", description = "Роль не USER")
    })
    @GetMapping("/api/v1/my/blood-units")
    public List<MyUnitResponse> myUnits(Authentication authentication) {
        List<MyUnitResponse> result = new ArrayList<>();
        for (BloodUnitView unit : service.myUnits(authentication.getName())) {
            result.add(MyUnitResponse.from(unit));
        }
        return result;
    }
}
