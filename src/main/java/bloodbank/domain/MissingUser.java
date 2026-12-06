package bloodbank.domain;

/** Пользователя с таким именем нет. Handler отвечает 404. */
public final class MissingUser extends RuntimeException {

    public MissingUser(String username) {
        super("Пользователь не найден: " + username);
    }
}
