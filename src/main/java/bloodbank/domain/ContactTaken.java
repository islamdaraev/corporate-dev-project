package bloodbank.domain;

/** Такой ИИН или почта уже есть у другого человека. Handler отвечает 409. */
public final class ContactTaken extends RuntimeException {

    public ContactTaken(String field) {
        super(field + " is already registered");
    }
}
