package bloodbank.handler;

import bloodbank.config.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Пользователи: только для главврача (правило в SecurityConfig, на изменении роли ещё @PreAuthorize). */
@RestController
@RequestMapping("/api/v1/users")
@SecurityRequirement(name = "bearerAuth")
public class UserController {

    private final UserService users;

    public UserController(UserService users) {
        this.users = users;
    }

    @Operation(summary = "Найти пользователя и его роль")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Имя и роль"),
            @ApiResponse(responseCode = "401", description = "Токена нет, он битый или просрочен"),
            @ApiResponse(responseCode = "403", description = "Нужна роль CHIEF_PHYSICIAN"),
            @ApiResponse(responseCode = "404", description = "Нет такого пользователя")
    })
    @GetMapping("/{username}")
    public UserResponse get(@PathVariable("username") String username) {
        return UserResponse.from(users.require(username));
    }

    @Operation(summary = "Найти получателя по ИИН, почте или имени")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Карточка человека, от ИИН только 4 цифры"),
            @ApiResponse(responseCode = "400", description = "Пустой запрос"),
            @ApiResponse(responseCode = "401", description = "Токена нет, он битый или просрочен"),
            @ApiResponse(responseCode = "403", description = "Нужна роль CHIEF_PHYSICIAN"),
            @ApiResponse(responseCode = "404", description = "Никого не нашли")
    })
    @PostMapping("/search")
    public UserCardResponse search(@Valid @RequestBody UserSearchRequest body) {
        return UserCardResponse.from(users.search(body.query()));
    }

    @Operation(summary = "Назначить или снять роль лаборанта", description = "Действует после следующего входа")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Роль изменена"),
            @ApiResponse(responseCode = "400", description = "Роль не USER и не LAB_TECHNICIAN"),
            @ApiResponse(responseCode = "401", description = "Токена нет, он битый или просрочен"),
            @ApiResponse(responseCode = "403", description = "Нужна роль CHIEF_PHYSICIAN"),
            @ApiResponse(responseCode = "404", description = "Нет такого пользователя"),
            @ApiResponse(responseCode = "409", description = "Свою роль, роль главврача или получателя менять нельзя")
    })
    @PutMapping("/{username}/role")
    public UserResponse changeRole(@PathVariable("username") String username,
                                   @Valid @RequestBody ChangeRoleRequest body,
                                   Authentication authentication) {
        return UserResponse.from(users.changeRole(username, body.role(), authentication.getName()));
    }
}
