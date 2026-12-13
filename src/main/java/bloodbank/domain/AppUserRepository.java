package bloodbank.domain;

import java.util.Optional;

/** Что нужно сервисам от хранилища пользователей. */
public interface AppUserRepository {

    /** Записывает пользователя сразу в базу (flush). Если имя, ИИН или почта заняты, база откажет. */
    void add(AppUser user, Profile profile);

    /** Имя передаётся уже в нижнем регистре. */
    Optional<AppUser> findByUsername(String username);

    Optional<Profile> findProfile(String username);

    /** Имя того, у кого этот ИИН. */
    Optional<String> findUsernameByIin(String iin);

    /** Почта передаётся уже в нижнем регистре. */
    Optional<String> findUsernameByEmail(String email);

    boolean existsWithRole(Role role);

    void changeRole(String username, Role role);
}
