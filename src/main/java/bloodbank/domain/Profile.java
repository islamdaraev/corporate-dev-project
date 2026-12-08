package bloodbank.domain;

/** Данные человека из регистрации. Любое поле может быть пустым (null). */
public record Profile(String fullName, String iin, String phone, String email) {

    public static final Profile EMPTY = new Profile(null, null, null, null);
}
