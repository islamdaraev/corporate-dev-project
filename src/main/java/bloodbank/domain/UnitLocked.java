package bloodbank.domain;

/** В этом статусе пакет менять нельзя. Handler отвечает 409. */
public final class UnitLocked extends RuntimeException {

    public UnitLocked(String message) {
        super(message);
    }
}
