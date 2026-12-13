package bloodbank.handler;

import bloodbank.domain.BloodUnitView;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.UUID;

/**
 * Полная карточка пакета для СОТРУДНИКОВ: id, номер, статус, название и, если есть,
 * группа крови, резус и получатель. USER эту карточку не получает (у него MyUnitResponse).
 * Пустые поля в JSON не попадают (@JsonInclude): старый клиент их просто не увидит.
 * Сущность BloodUnitEntity в JSON не попадает: иначе форма таблицы стала бы публичной.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record BloodUnitResponse(UUID id, String businessKey, String status, String title,
                                String bloodGroup, String rhFactor, String recipient) {

    public static BloodUnitResponse from(BloodUnitView view) {
        return new BloodUnitResponse(
                view.id().value(),
                view.number().value(),
                view.status().name(),
                view.title(),
                view.bloodGroup() == null ? null : view.bloodGroup().name(),
                view.rhFactor() == null ? null : view.rhFactor().name(),
                view.recipient());
    }
}
