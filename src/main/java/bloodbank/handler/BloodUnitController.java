package bloodbank.handler;

import bloodbank.config.BloodUnitService;
import bloodbank.domain.BloodUnitId;
import bloodbank.domain.BloodUnitNumber;
import bloodbank.domain.BloodUnitView;
import bloodbank.domain.StatusChange;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Один ресурс: пакет крови. Создать, прочитать, изменить (PUT, PATCH), удалить (DELETE),
 * сменить статус (test, release и закрытый issue), назначить получателя и прочитать историю.
 * Кто звонит, берём из Authentication (имя из токена), а не из JSON: в теле имя можно написать любое.
 * Кому что можно, решают SecurityConfig (по роли) и сервис (по владельцу).
 * В этом классе нет EntityManager и нет сущности.
 */
@RestController
@RequestMapping("/api/v1/blood-units")
@SecurityRequirement(name = "bearerAuth")
public class BloodUnitController {

    private final BloodUnitService service;

    public BloodUnitController(BloodUnitService service) {
        this.service = service;
    }

    @Operation(summary = "Зарегистрировать пакет крови")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Создан. Заголовок Location это адрес GET"),
            @ApiResponse(responseCode = "400", description = "Номер или название пустое, название длиннее 120, неверная группа крови или резус"),
            @ApiResponse(responseCode = "401", description = "Токена нет, он битый или просрочен"),
            @ApiResponse(responseCode = "403", description = "Нужна роль сотрудника"),
            @ApiResponse(responseCode = "409", description = "Пакет с таким номером уже есть")
    })
    @PostMapping
    public ResponseEntity<BloodUnitResponse> create(@Valid @RequestBody CreateBloodUnit body,
                                                    Authentication authentication) {
        BloodUnitView created = service.register(
                BloodUnitId.newId(), new BloodUnitNumber(body.businessKey()), body.title(),
                body.bloodGroup(), body.rhFactor(), authentication.getName());
        URI location = URI.create("/api/v1/blood-units/" + created.id());
        return ResponseEntity.created(location).body(BloodUnitResponse.from(created));
    }

    @Operation(summary = "Прочитать пакет крови по id", description = "Только сотрудники")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Пакет найден"),
            @ApiResponse(responseCode = "400", description = "id в пути не UUID"),
            @ApiResponse(responseCode = "401", description = "Токена нет, он битый или просрочен"),
            @ApiResponse(responseCode = "403", description = "Нужна роль сотрудника"),
            @ApiResponse(responseCode = "404", description = "Пакета с таким id нет")
    })
    @GetMapping("/{id}")
    // имя "id" пишем явно: без родителя Spring Boot компилятор не сохраняет имена параметров
    public BloodUnitResponse get(@PathVariable("id") UUID id) {
        return BloodUnitResponse.from(service.require(unitId(id)));
    }

    @Operation(summary = "История статусов с датами",
            description = "Сотрудники видят любой пакет и имена. USER видит только свой пакет и без имён")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Переходы по порядку"),
            @ApiResponse(responseCode = "401", description = "Токена нет, он битый или просрочен"),
            @ApiResponse(responseCode = "404", description = "Пакета нет или он не ваш")
    })
    @GetMapping("/{id}/history")
    public List<StatusChangeResponse> history(@PathVariable("id") UUID id, Authentication authentication) {
        boolean staff = isStaff(authentication);
        List<StatusChangeResponse> result = new ArrayList<>();
        for (StatusChange change : service.history(unitId(id), authentication.getName(), staff)) {
            result.add(StatusChangeResponse.from(change, staff));
        }
        return result;
    }

    @Operation(summary = "Заменить описание пакета",
            description = "Название, группа и резус целиком. Только в статусах COLLECTED и TESTED")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Изменён"),
            @ApiResponse(responseCode = "400", description = "Пустое или слишком длинное название"),
            @ApiResponse(responseCode = "401", description = "Токена нет, он битый или просрочен"),
            @ApiResponse(responseCode = "403", description = "Нужна роль сотрудника"),
            @ApiResponse(responseCode = "404", description = "Пакета с таким id нет"),
            @ApiResponse(responseCode = "409", description = "В этом статусе пакет изменить нельзя")
    })
    @PutMapping("/{id}")
    public BloodUnitResponse replace(@PathVariable("id") UUID id, @Valid @RequestBody ReplaceBloodUnit body,
                                     Authentication authentication) {
        return BloodUnitResponse.from(service.replace(unitId(id), body.title(), body.bloodGroup(),
                body.rhFactor(), authentication.getName()));
    }

    @Operation(summary = "Изменить часть описания пакета", description = "Только в статусах COLLECTED и TESTED")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Изменён"),
            @ApiResponse(responseCode = "400", description = "Ничего не прислали или название неверное"),
            @ApiResponse(responseCode = "401", description = "Токена нет, он битый или просрочен"),
            @ApiResponse(responseCode = "403", description = "Нужна роль сотрудника"),
            @ApiResponse(responseCode = "404", description = "Пакета с таким id нет"),
            @ApiResponse(responseCode = "409", description = "В этом статусе пакет изменить нельзя")
    })
    @PatchMapping("/{id}")
    public BloodUnitResponse patch(@PathVariable("id") UUID id, @Valid @RequestBody PatchBloodUnit body,
                                   Authentication authentication) {
        return BloodUnitResponse.from(service.patch(unitId(id), body.title(), body.bloodGroup(),
                body.rhFactor(), authentication.getName()));
    }

    @Operation(summary = "Удалить ошибочно заведённый пакет",
            description = "Только CHIEF_PHYSICIAN и только в статусе COLLECTED")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Удалён"),
            @ApiResponse(responseCode = "401", description = "Токена нет, он битый или просрочен"),
            @ApiResponse(responseCode = "403", description = "Нужна роль CHIEF_PHYSICIAN"),
            @ApiResponse(responseCode = "404", description = "Пакета с таким id нет"),
            @ApiResponse(responseCode = "409", description = "Удалить можно только COLLECTED")
    })
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable("id") UUID id, Authentication authentication) {
        service.delete(unitId(id), authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Назначить получателя", description = "Только CHIEF_PHYSICIAN, получатель с ролью USER")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Назначен"),
            @ApiResponse(responseCode = "400", description = "Пустое имя или у пользователя роль не USER"),
            @ApiResponse(responseCode = "401", description = "Токена нет, он битый или просрочен"),
            @ApiResponse(responseCode = "403", description = "Нужна роль CHIEF_PHYSICIAN"),
            @ApiResponse(responseCode = "404", description = "Нет такого пакета или пользователя"),
            @ApiResponse(responseCode = "409", description = "Пакет уже выдан или списан")
    })
    @PutMapping("/{id}/recipient")
    public BloodUnitResponse assignRecipient(@PathVariable("id") UUID id,
                                             @Valid @RequestBody AssignRecipientRequest body,
                                             Authentication authentication) {
        return BloodUnitResponse.from(
                service.assignRecipient(unitId(id), body.username(), authentication.getName()));
    }

    @Operation(summary = "Отправить пакет на анализы (COLLECTED -> TESTED)", description = "Могут сотрудники")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Статус теперь TESTED"),
            @ApiResponse(responseCode = "401", description = "Токена нет, он битый или просрочен"),
            @ApiResponse(responseCode = "403", description = "Нужна роль сотрудника"),
            @ApiResponse(responseCode = "404", description = "Пакета с таким id нет"),
            @ApiResponse(responseCode = "409", description = "Из текущего статуса так перейти нельзя")
    })
    @PostMapping("/{id}/test")
    public BloodUnitResponse sendToTest(@PathVariable("id") UUID id, Authentication authentication) {
        return BloodUnitResponse.from(service.sendToTest(unitId(id), authentication.getName()));
    }

    @Operation(summary = "Допустить пакет к выдаче (TESTED -> RELEASED)", description = "Могут сотрудники")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Статус теперь RELEASED"),
            @ApiResponse(responseCode = "401", description = "Токена нет, он битый или просрочен"),
            @ApiResponse(responseCode = "403", description = "Нужна роль сотрудника"),
            @ApiResponse(responseCode = "404", description = "Пакета с таким id нет"),
            @ApiResponse(responseCode = "409", description = "Из текущего статуса так перейти нельзя")
    })
    @PostMapping("/{id}/release")
    public BloodUnitResponse release(@PathVariable("id") UUID id, Authentication authentication) {
        return BloodUnitResponse.from(service.release(unitId(id), authentication.getName()));
    }

    @Operation(summary = "Выдать пакет в больницу (RELEASED -> ISSUED)",
            description = "Закрытое действие: только CHIEF_PHYSICIAN. У пакета должен быть получатель. "
                    + "После записи статуса сервис сообщает больнице (POST /notifications). Если больница не ответила, "
                    + "пакет всё равно остаётся ISSUED и ответ 200: ошибка больницы только пишется в лог")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Выдан, статус теперь ISSUED (даже если больница недоступна)"),
            @ApiResponse(responseCode = "401", description = "Токена нет, он битый или просрочен"),
            @ApiResponse(responseCode = "403", description = "Роль не подходит (нужна CHIEF_PHYSICIAN)"),
            @ApiResponse(responseCode = "404", description = "Пакета с таким id нет"),
            @ApiResponse(responseCode = "409", description = "Правила не разрешают выдачу или нет получателя")
    })
    @PostMapping("/{id}/issue")
    public BloodUnitResponse issue(@PathVariable("id") UUID id, Authentication authentication) {
        // имя берём из токена. Поля actor или role в JSON мы не читаем вообще
        return BloodUnitResponse.from(service.issue(unitId(id), authentication.getName()));
    }

    private static BloodUnitId unitId(UUID id) {
        return new BloodUnitId(id.toString());
    }

    // "белый список": сотрудником считается только тот, у кого есть одна из этих двух ролей
    private static boolean isStaff(Authentication authentication) {
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            String role = authority.getAuthority();
            if (role.equals("ROLE_LAB_TECHNICIAN") || role.equals("ROLE_CHIEF_PHYSICIAN")) {
                return true;
            }
        }
        return false;
    }
}
