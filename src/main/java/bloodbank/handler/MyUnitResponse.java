package bloodbank.handler;

import bloodbank.domain.BloodUnitView;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.UUID;

/** Что видит USER о своём пакете: только нужное для слежения. Названия и имён сотрудников здесь нет. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MyUnitResponse(UUID id, String businessKey, String status, String bloodGroup, String rhFactor) {

    public static MyUnitResponse from(BloodUnitView view) {
        return new MyUnitResponse(
                view.id().value(),
                view.number().value(),
                view.status().name(),
                view.bloodGroup() == null ? null : view.bloodGroup().name(),
                view.rhFactor() == null ? null : view.rhFactor().name());
    }
}
