package bloodbank.domain;

/** Пакет нельзя выдать: не назначено, кому. Handler отвечает 409. */
public final class RecipientMissing extends RuntimeException {

    public RecipientMissing() {
        super("У пакета нет получателя: сначала назначьте, кому его выдать");
    }
}
