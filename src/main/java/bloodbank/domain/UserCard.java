package bloodbank.domain;

/** Карточка человека: имя для входа, роль и данные из регистрации. */
public record UserCard(String username, Role role, Profile profile) {
}
