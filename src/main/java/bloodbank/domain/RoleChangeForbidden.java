package bloodbank.domain;

/** Эту роль менять нельзя (своя, главврача или получателя пакетов). Handler отвечает 409. */
public final class RoleChangeForbidden extends RuntimeException {

    public RoleChangeForbidden(String message) {
        super(message);
    }
}
