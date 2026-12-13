package bloodbank.domain;

/** Такое имя уже есть. Handler отвечает 409. */
public final class UsernameTaken extends RuntimeException {

    public UsernameTaken(String username) {
        super("Имя занято: " + username);
    }
}
