package bloodbank.domain;

/**
 * Как пакет выглядит для вызывающего: id, номер, статус, название.
 * Группа крови, резус и получатель необязательные: если их нет, они null.
 * recipient это имя пользователя, которому назначен пакет.
 * Это обычная запись Java из domain. Сущность из persistence наружу не выходит,
 * handler превращает этот вид в JSON-ответ.
 */
public record BloodUnitView(BloodUnitId id, BloodUnitNumber number, BloodUnitStatus status, String title,
                            BloodGroup bloodGroup, RhFactor rhFactor, String recipient) {

    /** Пакет без получателя: так он выглядит сразу после создания. */
    public BloodUnitView(BloodUnitId id, BloodUnitNumber number, BloodUnitStatus status, String title,
                         BloodGroup bloodGroup, RhFactor rhFactor) {
        this(id, number, status, title, bloodGroup, rhFactor, null);
    }
}
