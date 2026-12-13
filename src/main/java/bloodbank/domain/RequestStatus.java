package bloodbank.domain;

/** Заявка на кровь: на рассмотрении, одобрена или отклонена. Слова те же, что в CHECK таблицы (V7). */
public enum RequestStatus {
    NEW, APPROVED, REJECTED
}
