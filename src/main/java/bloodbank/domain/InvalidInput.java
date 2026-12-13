package bloodbank.domain;

/** Присланные данные не проходят правила (имя, пароль, получатель, роль). Handler отвечает 400. */
public final class InvalidInput extends RuntimeException {

    public InvalidInput(String message) {
        super(message);
    }
}
