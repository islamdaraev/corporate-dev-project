package bloodbank.handler;

/** Слишком много попыток входа или регистрации. ApiErrors отвечает 429 и говорит, через сколько повторить. */
public final class TooManyAttempts extends RuntimeException {

    private final long retryAfterSeconds;

    public TooManyAttempts(long retryAfterSeconds) {
        super("too many attempts, try again later");
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
