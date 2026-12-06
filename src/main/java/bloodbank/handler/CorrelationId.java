package bloodbank.handler;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Номер запроса. Его заводит один CorrelationFilter, кладёт в MDC (оттуда он попадает в каждую
 * строку лога) и в ответ. Остальные места (ApiErrors, SecurityErrors, клиент больницы) только читают.
 */
public final class CorrelationId {

    /** Ключ в MDC. Тот же ключ стоит в шаблоне лога: %X{correlationId}. */
    public static final String KEY = "correlationId";

    /** Заголовок и в запросе, и в ответе, и в вызове больницы. */
    public static final String HEADER = "X-Correlation-Id";

    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private CorrelationId() {
    }

    /**
     * Если клиент прислал нормальный X-Correlation-Id, повторяем его.
     * Нормальный это до 64 символов: буквы, цифры, точка, подчёркивание, дефис.
     * Если заголовка нет или он странный, придумываем свой, чтобы мусор не попал ни в лог, ни в ответ.
     * Вызывает только CorrelationFilter: это единственное место, где id рождается.
     */
    static String fromRequest(HttpServletRequest req) {
        String id = req.getHeader(HEADER);
        if (id == null || !SAFE_ID.matcher(id).matches()) {
            return UUID.randomUUID().toString();
        }
        return id;
    }

    /** Что вернуть, если номера нет: значит, CorrelationFilter не отработал (или код идёт вне запроса). */
    public static final String MISSING = "missing";

    /** Номер текущего запроса из MDC. Сами мы его здесь не придумываем: id рождается только в фильтре. */
    public static String current() {
        String id = MDC.get(KEY);
        return id == null || id.isBlank() ? MISSING : id;
    }
}
