package bloodbank.config;

import bloodbank.domain.AppUser;
import bloodbank.domain.AppUserRepository;
import bloodbank.domain.BloodUnitRepository;
import bloodbank.domain.ContactTaken;
import bloodbank.domain.InvalidInput;
import bloodbank.domain.MissingUser;
import bloodbank.domain.Profile;
import bloodbank.domain.Role;
import bloodbank.domain.RoleChangeForbidden;
import bloodbank.domain.UserCard;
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
 * Пользователи: регистрация, поиск, первый главврач и назначение ролей.
 * Пароль здесь превращается в хэш и дальше не живёт: ни в таблице, ни в ответе, ни в логе.
 * ИИН в лог тоже не пишем.
 */
@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9._-]{3,32}");
    private static final int PASSWORD_MIN = 8;
    private static final Pattern IIN = Pattern.compile("[0-9]{12}");
    private static final Pattern PHONE = Pattern.compile("\\+?[0-9]{10,15}");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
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
        return create(username, password, Role.USER, Profile.EMPTY);
    }

    /** Та же регистрация, но с данными человека. */
    @Transactional
    public AppUser register(String username, String password, Profile profile) {
        return create(username, password, Role.USER, checked(profile));
    }

    /**
     * Первый главврач (вызывает только AdminBootstrap при запуске, из HTTP сюда не попасть).
     * Занятое имя никого не повышает: иначе посторонний, занявший это имя, стал бы главврачом.
     */
    @Transactional
    public AppUser createFirstChief(String username, String password) {
        return create(username, password, Role.CHIEF_PHYSICIAN, Profile.EMPTY);
    }

    public boolean chiefExists() {
        return users.existsWithRole(Role.CHIEF_PHYSICIAN);
    }

    /** Найти пользователя по имени. Нет такого: MissingUser (404). */
    public AppUser require(String username) {
        String name = normalize(username);
        return users.findByUsername(name).orElseThrow(() -> new MissingUser(name));
    }

    /** Карточка человека по имени для входа. */
    public UserCard card(String username) {
        AppUser user = require(username);
        return new UserCard(user.username(), user.role(),
                users.findProfile(user.username()).orElse(Profile.EMPTY));
    }

    /**
     * Врач ищет получателя: 12 цифр это ИИН, есть @ это почта, иначе имя.
     * По 12 цифрам имя НЕ ищем: иначе кто-то взял бы себе имя из чужого ИИН и получил бы чужой пакет.
     */
    @PreAuthorize("hasRole('CHIEF_PHYSICIAN')")
    public UserCard search(String query) {
        String text = query.trim();
        if (IIN.matcher(text).matches()) {
            return card(users.findUsernameByIin(text).orElseThrow(() -> new MissingUser("по этому ИИН")));
        }
        if (text.contains("@")) {
            return card(users.findUsernameByEmail(text.toLowerCase(Locale.ROOT))
                    .orElseThrow(() -> new MissingUser("по этой почте")));
        }
        return card(text);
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

    /** Все четыре поля необязательные (главврач и старые аккаунты без них), но заполненные должны быть верными. */
    private static Profile checked(Profile profile) {
        String fullName = trimmed(profile.fullName());
        String iin = trimmed(profile.iin());
        String phone = trimmed(profile.phone());
        String email = trimmed(profile.email());
        if (fullName != null && (fullName.length() < 2 || fullName.length() > 100)) {
            throw new InvalidInput("fullName must be 2-100 characters");
        }
        if (iin != null && !IIN.matcher(iin).matches()) {
            throw new InvalidInput("iin must be 12 digits");
        }
        if (phone != null) {
            phone = phone.replaceAll("[ ()-]", "");
            if (!PHONE.matcher(phone).matches()) {
                throw new InvalidInput("phone must be 10-15 digits");
            }
        }
        if (email != null) {
            email = email.toLowerCase(Locale.ROOT);
            if (email.length() > 100 || !EMAIL.matcher(email).matches()) {
                throw new InvalidInput("email is not valid");
            }
        }
        return new Profile(fullName, iin, phone, email);
    }

    /** Пустая строка это то же самое, что поле не заполнено. */
    private static String trimmed(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private AppUser create(String username, String password, Role role, Profile profile) {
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
        if (profile.iin() != null && users.findUsernameByIin(profile.iin()).isPresent()) {
            throw new ContactTaken("iin");
        }
        if (profile.email() != null && users.findUsernameByEmail(profile.email()).isPresent()) {
            throw new ContactTaken("email");
        }
        AppUser user = new AppUser(UUID.randomUUID(), name, encoder.encode(password), role);
        try {
            users.add(user, profile);
        } catch (DataIntegrityViolationException ex) {
            // две регистрации одновременно: проверку выше прошли обе, а UNIQUE в базе пустит только одну
            if (profile.iin() == null && profile.email() == null) {
                throw new UsernameTaken(name);
            }
            throw new ContactTaken("username, iin or email");
        }
        log.info("новый пользователь {} с ролью {}", name, role);
        return user;
    }
}
