package bloodbank.handler;

import bloodbank.domain.UserCard;

/** Карточка человека в ответе. От ИИН наружу выходят только последние 4 цифры. */
public record UserCardResponse(String username, String role, String fullName, String iinLast4,
                               String phone, String email) {

    public static UserCardResponse from(UserCard card) {
        String iin = card.profile().iin();
        return new UserCardResponse(card.username(), card.role().name(), card.profile().fullName(),
                iin == null ? null : iin.substring(iin.length() - 4),
                card.profile().phone(), card.profile().email());
    }
}
