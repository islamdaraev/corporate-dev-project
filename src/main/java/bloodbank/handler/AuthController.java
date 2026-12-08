package bloodbank.handler;

import bloodbank.config.TokenService;
import bloodbank.config.UserService;
import bloodbank.domain.Profile;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Регистрация и вход. Единственное место, где мы видим пароль. Оба адреса открыты без токена,
 * поэтому оба защищены от перебора (AttemptLimiter).
 * Неверное имя и неверный пароль дают ОДИН ответ (см. ApiErrors), чтобы не подсказать, какие имена есть.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthenticationManager authentication;
    private final TokenService tokens;
    private final UserService users;
    private final AttemptLimiter limiter;

    public AuthController(AuthenticationManager authentication, TokenService tokens,
                          UserService users, AttemptLimiter limiter) {
        this.authentication = authentication;
        this.tokens = tokens;
        this.users = users;
        this.limiter = limiter;
    }

    @Operation(summary = "Зарегистрироваться",
            description = "Роль всегда USER: он только следит за пакетами, которые ему назначили")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Пользователь создан"),
            @ApiResponse(responseCode = "400", description = "Имя, пароль или данные не проходят правила"),
            @ApiResponse(responseCode = "409", description = "Имя, ИИН или почта заняты"),
            @ApiResponse(responseCode = "429", description = "Слишком много запросов на регистрацию с этого адреса")
    })
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@RequestBody RegisterRequest body, HttpServletRequest request) {
        limiter.registration(request.getRemoteAddr());
        Profile profile = new Profile(body.fullName(), body.iin(), body.phone(), body.email());
        return UserResponse.from(users.register(body.username(), body.password(), profile));
    }

    @Operation(summary = "Войти и получить токен",
            description = "Токен действует 15 минут. Дальше: заголовок Authorization: Bearer <токен>")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Токен выдан"),
            @ApiResponse(responseCode = "400", description = "Имя или пароль пустые"),
            @ApiResponse(responseCode = "401", description = "Неверное имя или пароль"),
            @ApiResponse(responseCode = "429", description = "Слишком много неудачных попыток")
    })
    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest request) {
        String address = request.getRemoteAddr();
        limiter.startLogin(address, body.username());
        Authentication user = authentication.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(body.username(), body.password()));
        limiter.loginSucceeded(address, body.username());
        return new TokenResponse(tokens.issue(user), "Bearer", TokenService.LIFETIME.toSeconds());
    }
}
