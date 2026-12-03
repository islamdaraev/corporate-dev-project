package bloodbank.handler;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Защита от перебора: сколько раз подряд можно пробовать войти и регистрироваться.
 *
 * Вход считается по паре "адрес + имя": если считать только по имени, посторонний мог бы нарочно
 * ошибаться и запереть главврача. Попытка записывается ДО проверки пароля, а успешный вход всё обнуляет:
 * иначе много одновременных запросов прошли бы все сразу, пока ни одна неудача ещё не записана.
 *
 * Ограничения (честно): счётчики в памяти и пропадают при перезапуске; перебор с множества адресов
 * так не поймать; за прокси у всех был бы один адрес.
 */
@Component
public class AttemptLimiter {

    private static final int CLEANUP_SIZE = 10_000;

    private final Clock clock;
    private final int loginMax;
    private final Duration loginWindow;
    private final int registerMax;
    private final Duration registerWindow;
    private final Map<String, Deque<Instant>> attempts = new HashMap<>();

    public AttemptLimiter(Clock clock,
                          @Value("${app.limits.login-max-failures}") int loginMax,
                          @Value("${app.limits.login-window}") Duration loginWindow,
                          @Value("${app.limits.register-max-requests}") int registerMax,
                          @Value("${app.limits.register-window}") Duration registerWindow) {
        this.clock = clock;
        this.loginMax = loginMax;
        this.loginWindow = loginWindow;
        this.registerMax = registerMax;
        this.registerWindow = registerWindow;
    }

    /** Перед проверкой пароля. Превышен предел: TooManyAttempts, пароль даже не проверяется. */
    public synchronized void startLogin(String address, String username) {
        take(loginKey(address, username), loginMax, loginWindow);
    }

    /** Вход удался: неудачи забываются. */
    public synchronized void loginSucceeded(String address, String username) {
        attempts.remove(loginKey(address, username));
    }

    /** Каждый запрос на регистрацию, удачный он или нет. */
    public synchronized void registration(String address) {
        take("register|" + address, registerMax, registerWindow);
    }

    private String loginKey(String address, String username) {
        return "login|" + address + "|" + username.toLowerCase(Locale.ROOT);
    }

    private void take(String key, int max, Duration window) {
        Instant now = clock.instant();
        removeOldKeys(now);
        Deque<Instant> times = attempts.computeIfAbsent(key, k -> new ArrayDeque<>());
        // выкидываем попытки, которые уже вышли за окно
        while (!times.isEmpty() && !times.peekFirst().plus(window).isAfter(now)) {
            times.pollFirst();
        }
        if (times.size() >= max) {
            long seconds = Duration.between(now, times.peekFirst().plus(window)).toSeconds();
            throw new TooManyAttempts(Math.max(1, seconds));
        }
        times.addLast(now);
    }

    // чтобы память не росла без конца, если кто-то перебирает много разных имён
    private void removeOldKeys(Instant now) {
        if (attempts.size() < CLEANUP_SIZE) {
            return;
        }
        Duration longest = loginWindow.compareTo(registerWindow) > 0 ? loginWindow : registerWindow;
        attempts.values().removeIf(times -> times.isEmpty() || !times.peekLast().plus(longest).isAfter(now));
    }
}
