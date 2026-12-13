package bloodbank.handler;

import bloodbank.domain.AppUser;

/** Пользователь в ответе: только имя и роль. Хэш пароля наружу не выходит. */
public record UserResponse(String username, String role) {

    public static UserResponse from(AppUser user) {
        return new UserResponse(user.username(), user.role().name());
    }
}
