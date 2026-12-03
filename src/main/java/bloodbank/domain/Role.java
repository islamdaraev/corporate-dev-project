package bloodbank.domain;

/**
 * Роли пользователей. USER только следит за своими пакетами,
 * LAB_TECHNICIAN и CHIEF_PHYSICIAN это сотрудники. Слова те же, что в CHECK таблицы app_user (V4).
 */
public enum Role {
    USER, LAB_TECHNICIAN, CHIEF_PHYSICIAN
}
