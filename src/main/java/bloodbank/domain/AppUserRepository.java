package bloodbank.domain;

import java.util.Optional;

/** Что нужно сервисам от хранилища пользователей. */
public interface AppUserRepository {

    /** Записывает пользователя сразу в базу (flush). Если имя занято, база откажет, а UserService бросит UsernameTaken. */
    void add(AppUser user);

    /** Имя передаётся уже в нижнем регистре. */
    Optional<AppUser> findByUsername(String username);

    boolean existsWithRole(Role role);

    void changeRole(String username, Role role);
}
