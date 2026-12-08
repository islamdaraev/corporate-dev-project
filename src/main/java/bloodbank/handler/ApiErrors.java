package bloodbank.handler;

import bloodbank.domain.ContactTaken;
import bloodbank.domain.DuplicateBloodUnit;
import bloodbank.domain.ForbiddenTransition;
import bloodbank.domain.InvalidInput;
import bloodbank.domain.MissingBloodUnit;
import bloodbank.domain.MissingRequest;
import bloodbank.domain.MissingUser;
import bloodbank.domain.RecipientMissing;
import bloodbank.domain.RequestConflict;
import bloodbank.domain.RoleChangeForbidden;
import bloodbank.domain.UnitLocked;
import bloodbank.domain.UsernameTaken;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Arrays;
import java.util.UUID;

/**
 * Единственное место, которое знает про коды 400, 401, 403, 404, 409, 415, 429 и 500
 * (401 и 403 из цепочки фильтров пишет SecurityErrors, но тело у них такое же).
 * Исключения из domain про HTTP ничего не знают, здесь мы превращаем их в ApiError.
 */
@RestControllerAdvice
public class ApiErrors {

    private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);

    /** Пустое или слишком длинное поле: сервис даже не запускается. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> invalid(MethodArgumentNotValidException ex, HttpServletRequest req) {
        FieldError error = ex.getBindingResult().getFieldError();
        String message = error == null
                ? "request is not valid"
                : error.getField() + " " + error.getDefaultMessage();
        return answer(HttpStatus.BAD_REQUEST, "VALIDATION", message, correlation(req));
    }
    /** В адресе не то значение: не UUID (например номер BU-... вместо id), не тот статус или не дата. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> notUuid(MethodArgumentTypeMismatchException ex, HttpServletRequest req) {
        String expected = UUID.class.equals(ex.getRequiredType()) ? " must be a UUID" : " has a wrong value";
        return answer(HttpStatus.BAD_REQUEST, "VALIDATION", ex.getName() + expected, correlation(req));
    }

    /**
     * Тело запроса не читается. Чаще всего это не JSON, а если JSON верный, но в поле группы крови
     * или резуса стоит чужое слово, говорим какие слова можно.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> notJson(HttpMessageNotReadableException ex, HttpServletRequest req) {
        if (ex.getCause() instanceof InvalidFormatException wrong
                && wrong.getTargetType() != null && wrong.getTargetType().isEnum()
                && !wrong.getPath().isEmpty()) {
            String field = wrong.getPath().get(wrong.getPath().size() - 1).getFieldName();
            String allowed = Arrays.toString(wrong.getTargetType().getEnumConstants());
            return answer(HttpStatus.BAD_REQUEST, "VALIDATION", field + " must be one of " + allowed, correlation(req));
        }
        return answer(HttpStatus.BAD_REQUEST, "VALIDATION", "body must be JSON", correlation(req));
    }

    /** UUID правильный, но такой строки в таблице нет. */
    @ExceptionHandler(MissingBloodUnit.class)
    public ResponseEntity<ApiError> missing(MissingBloodUnit ex, HttpServletRequest req) {
        return answer(HttpStatus.NOT_FOUND, "NOT_FOUND", ex.getMessage(), correlation(req));
    }

    /** Исключение из лабы 3: номер уже есть, первая строка осталась. */
    @ExceptionHandler(DuplicateBloodUnit.class)
    public ResponseEntity<ApiError> duplicate(DuplicateBloodUnit ex, HttpServletRequest req) {
        return answer(HttpStatus.CONFLICT, "DUPLICATE", ex.getMessage(), correlation(req));
    }

    /** Правила не разрешают переход статуса. Строка в таблице не менялась. */
    @ExceptionHandler(ForbiddenTransition.class)
    public ResponseEntity<ApiError> forbiddenTransition(ForbiddenTransition ex, HttpServletRequest req) {
        return answer(HttpStatus.CONFLICT, "ILLEGAL_TRANSITION", ex.getMessage(), correlation(req));
    }

    /**
     * Неверное имя или неверный пароль при входе. Текст ОДИН на оба случая:
     * иначе по ответу можно узнать, какие имена пользователей существуют.
     */
    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ApiError> badLogin(BadCredentialsException ex, HttpServletRequest req) {
        return answer(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "bad username or password", correlation(req));
    }

    /**
     * Второй замок (@PreAuthorize на сервисе) сработал уже внутри контроллера. Без этого обработчика
     * его поймал бы общий Exception ниже и клиент увидел бы 500 вместо 403.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> forbidden(AccessDeniedException ex, HttpServletRequest req) {
        return answer(HttpStatus.FORBIDDEN, "FORBIDDEN", "not allowed for your role", correlation(req));
    }

    /** Имя, пароль, получатель или роль не проходят правила. */
    @ExceptionHandler(InvalidInput.class)
    public ResponseEntity<ApiError> invalidInput(InvalidInput ex, HttpServletRequest req) {
        return answer(HttpStatus.BAD_REQUEST, "VALIDATION", ex.getMessage(), correlation(req));
    }

    @ExceptionHandler(UsernameTaken.class)
    public ResponseEntity<ApiError> usernameTaken(UsernameTaken ex, HttpServletRequest req) {
        return answer(HttpStatus.CONFLICT, "USERNAME_TAKEN", ex.getMessage(), correlation(req));
    }

    @ExceptionHandler(ContactTaken.class)
    public ResponseEntity<ApiError> contactTaken(ContactTaken ex, HttpServletRequest req) {
        return answer(HttpStatus.CONFLICT, "CONTACT_TAKEN", ex.getMessage(), correlation(req));
    }

    @ExceptionHandler(MissingRequest.class)
    public ResponseEntity<ApiError> missingRequest(MissingRequest ex, HttpServletRequest req) {
        return answer(HttpStatus.NOT_FOUND, "NOT_FOUND", ex.getMessage(), correlation(req));
    }

    @ExceptionHandler(RequestConflict.class)
    public ResponseEntity<ApiError> requestConflict(RequestConflict ex, HttpServletRequest req) {
        return answer(HttpStatus.CONFLICT, "REQUEST_CONFLICT", ex.getMessage(), correlation(req));
    }

    @ExceptionHandler(MissingUser.class)
    public ResponseEntity<ApiError> missingUser(MissingUser ex, HttpServletRequest req) {
        return answer(HttpStatus.NOT_FOUND, "NOT_FOUND", ex.getMessage(), correlation(req));
    }

    @ExceptionHandler(RoleChangeForbidden.class)
    public ResponseEntity<ApiError> roleChange(RoleChangeForbidden ex, HttpServletRequest req) {
        return answer(HttpStatus.CONFLICT, "ROLE_CHANGE_FORBIDDEN", ex.getMessage(), correlation(req));
    }

    /** Выдать пакет "никому" нельзя. */
    @ExceptionHandler(RecipientMissing.class)
    public ResponseEntity<ApiError> noRecipient(RecipientMissing ex, HttpServletRequest req) {
        return answer(HttpStatus.CONFLICT, "NO_RECIPIENT", ex.getMessage(), correlation(req));
    }

    @ExceptionHandler(UnitLocked.class)
    public ResponseEntity<ApiError> locked(UnitLocked ex, HttpServletRequest req) {
        return answer(HttpStatus.CONFLICT, "UNIT_LOCKED", ex.getMessage(), correlation(req));
    }

    /** Защита от перебора: 429 и заголовок Retry-After, через сколько секунд можно повторить. */
    @ExceptionHandler(TooManyAttempts.class)
    public ResponseEntity<ApiError> tooMany(TooManyAttempts ex, HttpServletRequest req) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", String.valueOf(ex.retryAfterSeconds()))
                .body(new ApiError("TOO_MANY_ATTEMPTS", ex.getMessage(), correlation(req)));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiError> unsupportedType(HttpMediaTypeNotSupportedException ex, HttpServletRequest req) {
        return answer(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED", "content type is not supported", correlation(req));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> unsupportedMethod(HttpRequestMethodNotSupportedException ex, HttpServletRequest req) {
        return answer(HttpStatus.METHOD_NOT_ALLOWED, "UNSUPPORTED", "method is not supported", correlation(req));
    }

    /** Нет такого адреса вообще (не путать с 404 на несуществующий UUID). */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiError> noResource(NoResourceFoundException ex, HttpServletRequest req) {
        return answer(HttpStatus.NOT_FOUND, "NOT_FOUND", "resource not found", correlation(req));
    }

    /** Всё остальное: ошибка у нас. Клиент видит только INTERNAL, а подробности остаются в логе. */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> unexpected(Exception ex, HttpServletRequest req) {
        String id = correlation(req);
        log.error("unexpected error, correlationId={}", id, ex);
        return answer(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL", "unexpected error", id);
    }

    private ResponseEntity<ApiError> answer(HttpStatus status, String code, String message, String correlationId) {
        return ResponseEntity.status(status).body(new ApiError(code, message, correlationId));
    }

    /** Номер уже заведён в CorrelationFilter и лежит в MDC. Здесь его только читаем. */
    private String correlation(HttpServletRequest req) {
        return CorrelationId.current();
    }
}
