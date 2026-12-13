package bloodbank.domain;

/**
 * Внешний сервис (больница) сейчас не может ответить: таймаут, отказ соединения, 429 или 5xx.
 * Позже запрос может сработать. Это не ошибка клиента нашего API.
 */
public final class DownstreamUnavailable extends RuntimeException {

    public DownstreamUnavailable(String message) {
        super(message);
    }

    public DownstreamUnavailable(String message, Throwable cause) {
        super(message, cause);
    }
}
