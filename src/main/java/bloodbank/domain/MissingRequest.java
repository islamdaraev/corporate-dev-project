package bloodbank.domain;

import java.util.UUID;

/** Заявки с таким id нет. Handler отвечает 404. */
public final class MissingRequest extends RuntimeException {

    public MissingRequest(UUID id) {
        super("Заявка не найдена: " + id);
    }
}
