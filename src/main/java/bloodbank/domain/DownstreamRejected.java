package bloodbank.domain;

/**
 * Внешний сервис (больница) ответил 4xx, кроме 429: он не принял наш запрос.
 * Повтор того же запроса ничего не изменит.
 */
public final class DownstreamRejected extends RuntimeException {

    public DownstreamRejected(String message) {
        super(message);
    }
}
