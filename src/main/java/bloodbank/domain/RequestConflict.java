package bloodbank.domain;

/** С заявкой так нельзя: решение уже принято или открытых заявок слишком много. Handler отвечает 409. */
public final class RequestConflict extends RuntimeException {

    public RequestConflict(String message) {
        super(message);
    }
}
