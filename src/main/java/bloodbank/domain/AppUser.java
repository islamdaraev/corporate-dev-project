package bloodbank.domain;

import java.util.UUID;

/** Пользователь. Пароля здесь нет, только его хэш: из хэша пароль не восстановить. */
public record AppUser(UUID id, String username, String passwordHash, Role role) {
}
