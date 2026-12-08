package bloodbank.handler;

import bloodbank.config.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** "Мои данные" для USER. Чьи показать, решает имя из токена. */
@RestController
@SecurityRequirement(name = "bearerAuth")
public class ProfileController {

    private final UserService users;

    public ProfileController(UserService users) {
        this.users = users;
    }

    @Operation(summary = "Мои данные", description = "ФИО, телефон, почта и последние 4 цифры ИИН")
    @GetMapping("/api/v1/my/profile")
    public UserCardResponse profile(Authentication authentication) {
        return UserCardResponse.from(users.card(authentication.getName()));
    }
}
