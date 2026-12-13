package bloodbank.config;

import bloodbank.domain.AppUser;
import bloodbank.domain.AppUserRepository;
import bloodbank.domain.BloodUnitRepository;
import bloodbank.domain.InvalidInput;
import bloodbank.domain.MissingUser;
import bloodbank.domain.Role;
import bloodbank.domain.RoleChangeForbidden;
import bloodbank.domain.UsernameTaken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Пользователи: регистрация, первый главврач и назначение ролей.
 * Пароль здесь превращается в хэш и дальше не живёт: ни в таблице, ни в ответе, ни в логе.
 */
@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9._-]{3,32}");
    private static final int PASSWORD_MIN = 8;
    // BCrypt учитывает только первые 72 байта пароля: остальное он молча отрезал бы
    private static final int PASSWORD_MAX_BYTES = 72;

    private final AppUserRepository users;
    private final BloodUnitRepository units;
    private final PasswordEncoder encoder;

    public UserService(AppUserRepository users, BloodUnitRepository units, PasswordEncoder encoder) {
        this.users = users;
        this.units = units;
        this.encoder = encoder;
    }

    /** Имена без учёта регистра: Aidar и aidar это один человек. */
    public static String normalize(String username) {
        return username == null ? "" : username.toLowerCase(Locale.ROOT);
    }

    /** Открытая регистрация. Роль всегда USER: из запроса роль не читается вообще. */
    @Transactional
    public AppUser register(String username, String password) {
        return create(username, password, Role.USER);
    }

    /**
     * Первый главврач (вызывает только AdminBootstrap при запуске, из HTTP сюда не попасть).
     * Занятое имя никого не повышает: иначе посторонний, занявший это имя, стал бы главврачом.
     */
    @Transactional
    public AppUser createFirstChief(String username, String password) {
        return create(username, password, Role.CHIEF_PHYSICIAN);
    }

    public boolean chiefExists() {
        return users.existsWithRole(Role.CHIEF_PHYSICIAN);
    }

    /** Найти пользователя по имени. Нет такого: MissingUser (404). */
    public AppUser require(String username) {
        String name = normalize(username);
        return users.findByUsername(name).orElseThrow(() -> new MissingUser(name));
    }

    /**
     * Главврач назначает или снимает роль лаборанта. Роль главврача через API не выдаётся:
     * даже украденный пропуск главврача не создаст второго. Новая роль действует после следующего входа.
     */
    @PreAuthorize("hasRole('CHIEF_PHYSICIAN')")
    @Transactional
    public AppUser changeRole(String username, Role role, String actor) {
        if (role != Role.USER && role != Role.LAB_TECHNICIAN) {
            throw new InvalidInput("role must be USER or LAB_TECHNICIAN");
        }
        AppUser target = require(username);
        if (target.username().equals(actor)) {
            throw new RoleChangeForbidden("Свою роль изменить нельзя");
        }
        if (target.role() == Role.CHIEF_PHYSICIAN) {
            throw new RoleChangeForbidden("Роль главврача изменить нельзя");
        }
        if (role == Role.LAB_TECHNICIAN && units.hasUnitsOfRecipient(target.username())) {
            throw new RoleChangeForbidden("Пользователь получатель пакетов, сотрудником его сделать нельзя");
        }
        users.changeRole(target.username(), role);
        log.info("роль пользователя {}: {} -> {}, назначил {}", target.username(), target.role(), role, actor);
        return new AppUser(target.id(), target.username(), target.passwordHash(), role);
    }

    private AppUser create(String username, String password, Role role) {
        if (username == null || !USERNAME.matcher(username).matches()) {
            throw new InvalidInput("username must be 3-32 characters: latin letters, digits, dot, dash, underscore");
        }
        String name = normalize(username);
        if (password == null || password.length() < PASSWORD_MIN) {
            throw new InvalidInput("password must be at least 8 characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > PASSWORD_MAX_BYTES) {
            throw new InvalidInput("password must be at most 72 bytes");
        }
        if (password.equalsIgnoreCase(name)) {
            throw new InvalidInput("password must not be the same as username");
        }
        if (users.findByUsername(name).isPresent()) {
            throw new UsernameTaken(name);
        }
        AppUser user = new AppUser(UUID.randomUUID(), name, encoder.encode(password), role);
        try {
            users.add(user);
        } catch (DataIntegrityViolationException ex) {
            // две регистрации одновременно: проверку выше прошли обе, а UNIQUE в базе пустит только одну
            throw new UsernameTaken(name);
        }
        log.info("новый пользователь {} с ролью {}", name, role);
        return user;
    }
}
