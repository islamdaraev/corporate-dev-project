package bloodbank.config;

import bloodbank.domain.AppUser;
import bloodbank.domain.AppUserRepository;
import bloodbank.domain.BloodGroup;
import bloodbank.domain.BloodUnitId;
import bloodbank.domain.BloodUnitNumber;
import bloodbank.domain.BloodUnitRepository;
import bloodbank.domain.BloodUnitStatus;
import bloodbank.domain.BloodUnitView;
import bloodbank.domain.DownstreamRejected;
import bloodbank.domain.DownstreamUnavailable;
import bloodbank.domain.DuplicateBloodUnit;
import bloodbank.domain.ForbiddenTransition;
import bloodbank.domain.HospitalNotifier;
import bloodbank.domain.InvalidInput;
import bloodbank.domain.MissingBloodUnit;
import bloodbank.domain.MissingUser;
import bloodbank.domain.RecipientMissing;
import bloodbank.domain.RhFactor;
import bloodbank.domain.Role;
import bloodbank.domain.Rule;
import bloodbank.domain.StatusChange;
import bloodbank.domain.StatusHistoryRepository;
import bloodbank.domain.UnitLocked;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**D — Dependency Inversion
 * BloodUnitService зависит только от интерфейса Rule — не знает ни про TransitionRule
 * и ещё от интерфейсов репозиториев и HospitalNotifier — конкретики тоже не знает
 * S — Single Responsibility
 * Анотация **/
@Service
public class BloodUnitService {
    private static final Logger log = LoggerFactory.getLogger(BloodUnitService.class);

    private final Rule rules;/**Можно присвоить только один раз.**/
    private final BloodUnitRepository units;
    private final StatusHistoryRepository history;
    private final AppUserRepository users;
    private final HospitalNotifier notifier;
    private final TransactionTemplate transaction;

/**Конструктор получает правила, хранилища, порт оповещения и менеджер транзакций**/
    public BloodUnitService(Rule rules, BloodUnitRepository units, StatusHistoryRepository history,
                            AppUserRepository users, HospitalNotifier notifier,
                            PlatformTransactionManager transactionManager) {
        this.rules = rules;/** сохроняет правила **/
        this.units = units;
        this.history = history;
        this.users = users;
        this.notifier = notifier;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public BloodUnitStatus move(BloodUnitStatus from, BloodUnitStatus to) {
        rules.check(from, to);
        return to;
    }

    // ---------- смена статуса ----------

    /** Отправить пакет на анализы: COLLECTED -> TESTED. Могут обе роли сотрудников. */
    @Transactional
    public BloodUnitView sendToTest(BloodUnitId id, String actor) {
        return moveTo(require(id), BloodUnitStatus.TESTED, actor);
    }

    /** Анализы хорошие, пакет годен к выдаче: TESTED -> RELEASED. Могут обе роли сотрудников. */
    @Transactional
    public BloodUnitView release(BloodUnitId id, String actor) {
        return moveTo(require(id), BloodUnitStatus.RELEASED, actor);
    }

    /**
     * Списать пакет (COLLECTED, TESTED или RELEASED -> DISCARDED). Могут обе роли сотрудников.
     * Выданный или уже списанный пакет не пустят правила статусов (409).
     */
    @Transactional
    public BloodUnitView discard(BloodUnitId id, String reason, String actor) {
        BloodUnitView unit = moveTo(require(id), BloodUnitStatus.DISCARDED, actor);
        // причину пишет человек: убираем переводы строк, чтобы нельзя было подделать строку в логе
        String clean = reason.replace('\n', ' ').replace('\r', ' ');
        log.info("пакет {} списан, причина: {}", unit.number().value(), clean);
        return unit;
    }

    /** Статистика по статусам. Только главврач: это второй замок, первый в SecurityConfig. */
    @PreAuthorize("hasRole('CHIEF_PHYSICIAN')")
    public Map<String, Long> stats() {
        return units.countByStatus();
    }

    /** Запас по группам: только годные к выдаче. */
    @PreAuthorize("hasRole('CHIEF_PHYSICIAN')")
    public Map<String, Long> stock() {
        return units.countReleasedByGroup();
    }

    /**
     * Закрытое действие: выдать пакет в больницу (RELEASED -> ISSUED). Только главврач.
     * Это второй замок: первый стоит в цепочке фильтров (SecurityConfig), этот на самом методе.
     * Если роль не подходит, Spring бросает исключение ДО входа в метод: база и больница не трогаются.
     * Сначала проверяются правила статуса, потом получатель: выдать пакет "никому" нельзя.
     *
     * Звонок больнице это побочный эффект ПОСЛЕ коммита, а не часть транзакции:
     *   1. транзакция пишет ISSUED и историю и закрывается (commit);
     *   2. только потом зовём больницу.
     * Мешок с кровью уже ушёл, поэтому недоступная больница не должна возвращать его в RELEASED:
     * ошибка больницы только пишется в лог, а клиент получает обычный 200.
     * Поэтому на методе нет @Transactional: транзакцию открываем вручную и закрываем до звонка.
     */
    @PreAuthorize("hasRole('CHIEF_PHYSICIAN')")
    public BloodUnitView issue(BloodUnitId id, String actor) {
        BloodUnitView issued = transaction.execute(status -> {
            BloodUnitView unit = require(id);
            checkRules(unit.status(), BloodUnitStatus.ISSUED);
            if (unit.recipient() == null) {
                throw new RecipientMissing();
            }
            return moveTo(unit, BloodUnitStatus.ISSUED, actor);
        });
        tellHospital(issued);
        return issued;
    }

    /**
     * Сообщить больнице. Что бы ни случилось, наружу ошибка не выходит: статус уже записан и закоммичен.
     * Номер запроса (correlationId) в строке лога добавляет сам шаблон лога из MDC.
     * В лог пишем номер пакета и причину, но не тело ответа больницы.
     */
    private void tellHospital(BloodUnitView issued) {
        String number = issued.number().value();
        try {
            notifier.notifyIssued(number);
            log.info("больница получила сообщение о выдаче пакета {}", number);
        } catch (DownstreamUnavailable | DownstreamRejected ex) {
            log.warn("больница не получила сообщение о выдаче пакета {}, пакет остаётся выданным: {}",
                    number, ex.getMessage());
        } catch (RuntimeException ex) {
            // ошибка у нас самих, а не у больницы: пишем со стеком, но клиенту всё равно 200
            log.error("не удалось сообщить больнице о выдаче пакета {}, пакет остаётся выданным", number, ex);
        }
    }

    /**
     * Общий путь для всех трёх действий: спросить правила, записать статус, записать историю, вернуть новый вид.
     * Статус и история пишутся в одной транзакции: либо оба, либо ничего.
     * actor это имя из токена (Authentication.getName()), его в лог пишем, а сам токен никогда.
     */
    private BloodUnitView moveTo(BloodUnitView unit, BloodUnitStatus to, String actor) {
        checkRules(unit.status(), to);
        UUID id = unit.id().value();
        int changed = units.updateStatus(id, unit.status().name(), to.name());
        if (changed == 0) {
            throw new ForbiddenTransition("Статус пакета уже изменили, прочитайте его заново");
        }
        history.add(id, unit.status(), to, actor);
        log.info("пакет {}: {} -> {}, выполнил {}", unit.number().value(), unit.status(), to, actor);
        return new BloodUnitView(unit.id(), unit.number(), to, unit.title(), unit.bloodGroup(), unit.rhFactor(),
                unit.recipient());
    }

    private void checkRules(BloodUnitStatus from, BloodUnitStatus to) {
        try {
            rules.check(from, to);
        } catch (IllegalStateException ex) {
            // правила из domain бросают IllegalStateException, а наружу отдаём свою ошибку
            throw new ForbiddenTransition(ex.getMessage());
        }
    }

    // ---------- создание и чтение ----------

    /**
     * Одна транзакция на вызов: упало — ничего не сохранилось.
     * ACID: D — Durability (после выхода из метода commit, строка осталась)
     * и I — Isolation (транзакция короткая, PostgreSQL READ COMMITTED: другие видят только закоммиченное).
     */
    @Transactional
    public BloodUnitView register(BloodUnitId id, BloodUnitNumber number, String title, String actor) {
        return register(id, number, title, null, null, actor);
    }

    /**
     * То же самое, но с группой крови и резусом. Оба необязательные: можно передать null.
     * Вместе с пакетом пишется первая строка истории.
     */
    @Transactional
    public BloodUnitView register(BloodUnitId id, BloodUnitNumber number, String title,
                                  BloodGroup bloodGroup, RhFactor rhFactor, String actor) {
        save(id.value(), number, title, bloodGroup, rhFactor);
        history.add(id.value(), null, BloodUnitStatus.COLLECTED, actor);
        // новый пакет всегда начинает со статуса COLLECTED (так же, как пишет save)
        return new BloodUnitView(id, number, BloodUnitStatus.COLLECTED, title, bloodGroup, rhFactor);
    }

    /**
     * Прочитать пакет по id. Ничего не меняет: только загружает.
     * Если пакета нет, бросаем MissingBloodUnit, а handler превратит её в 404.
     */
    public BloodUnitView require(BloodUnitId id) {
        return units.findById(id.value()).orElseThrow(() -> new MissingBloodUnit(id.toString()));
    }

    /** "Мои пакеты": только те, что назначены этому пользователю. */
    public List<BloodUnitView> myUnits(String username) {
        return units.findByRecipient(username);
    }

    /** Список пакетов с фильтрами. */
    public List<BloodUnitView> search(BloodUnitStatus status, BloodGroup bloodGroup, RhFactor rhFactor,
                                      int page, int size) {
        return units.search(
                status == null ? null : status.name(),
                bloodGroup == null ? null : bloodGroup.name(),
                rhFactor == null ? null : rhFactor.name(),
                page, size);
    }

    /**
     * История пакета. Сотрудник видит любую, остальные только свою.
     * Это проверка ВЛАДЕЛЬЦА: цепочка фильтров знает роль, но не знает, чей пакет.
     * На чужой пакет отвечаем так же, как на несуществующий (404): иначе по ответу было бы видно,
     * что такой пакет есть. Так закрывается дыра IDOR (BOLA).
     */
    public List<StatusChange> history(BloodUnitId id, String username, boolean staff) {
        BloodUnitView unit = require(id);
        if (!staff && !username.equals(unit.recipient())) {
            log.warn("пользователь {} запросил чужой пакет {}", username, id);
            throw new MissingBloodUnit(id.toString());
        }
        return history.findByUnit(id.value());
    }

    // ---------- получатель ----------

    /** Назначить, кому пакет. Только главврач и только пользователю с ролью USER. */
    @PreAuthorize("hasRole('CHIEF_PHYSICIAN')")
    @Transactional
    public BloodUnitView assignRecipient(BloodUnitId id, String recipient, String actor) {
        BloodUnitView unit = require(id);
        String name = UserService.normalize(recipient);
        AppUser user = users.findByUsername(name).orElseThrow(() -> new MissingUser(name));
        if (user.role() != Role.USER) {
            throw new InvalidInput("recipient must have role USER");
        }
        if (units.assignRecipient(id.value(), name, actor) == 0) {
            throw new UnitLocked("Пакет уже выдан или списан, получателя менять нельзя");
        }
        log.info("пакет {}: получатель {}, назначил {}", unit.number().value(), name, actor);
        return require(id);
    }

    // ---------- изменение и удаление ----------

    /** PUT: заменить название, группу и резус целиком. Чего не прислали, то очищается. */
    @Transactional
    public BloodUnitView replace(BloodUnitId id, String title, BloodGroup bloodGroup, RhFactor rhFactor,
                                 String actor) {
        require(id);
        return writeDescription(id, title, bloodGroup, rhFactor, actor);
    }

    /** PATCH: поменять только то, что прислали. null значит "оставить как есть". */
    @Transactional
    public BloodUnitView patch(BloodUnitId id, String title, BloodGroup bloodGroup, RhFactor rhFactor,
                               String actor) {
        if (title == null && bloodGroup == null && rhFactor == null) {
            throw new InvalidInput("send at least one of title, bloodGroup, rhFactor");
        }
        if (title != null && title.isBlank()) {
            throw new InvalidInput("title must not be blank");
        }
        BloodUnitView unit = require(id);
        return writeDescription(id,
                title != null ? title : unit.title(),
                bloodGroup != null ? bloodGroup : unit.bloodGroup(),
                rhFactor != null ? rhFactor : unit.rhFactor(),
                actor);
    }

    // статус, номер и получатель здесь не меняются: иначе можно было бы обойти закрытую выдачу
    private BloodUnitView writeDescription(BloodUnitId id, String title, BloodGroup bloodGroup, RhFactor rhFactor,
                                           String actor) {
        int changed = units.updateDescription(id.value(), title,
                bloodGroup == null ? null : bloodGroup.name(),
                rhFactor == null ? null : rhFactor.name());
        if (changed == 0) {
            // начиная с RELEASED пакет заморожен: менять группу крови допущенного пакета опасно
            throw new UnitLocked("Описание можно менять только в статусах COLLECTED и TESTED");
        }
        log.info("пакет {}: описание изменил {}", id, actor);
        return require(id);
    }

    /** Удалить ошибочно заведённый пакет. Только главврач и только в статусе COLLECTED. */
    @PreAuthorize("hasRole('CHIEF_PHYSICIAN')")
    @Transactional
    public void delete(BloodUnitId id, String actor) {
        BloodUnitView unit = require(id);
        if (units.deleteCollected(id.value()) == 0) {
            throw new UnitLocked("Удалить можно только пакет в статусе COLLECTED");
        }
        log.info("пакет {} удалён, удалил {}", unit.number().value(), actor);
    }

    /**
     * Две вставки в ОДНОЙ транзакции: вторая падает, откатывается всё.
     * ACID: A — Atomicity. Либо обе вставки, либо ни одной (count = 0).
     * Ошибку про дубликат мы не прячем, а бросаем заново как DuplicateBloodUnit (см. save):
     * если бы просто вернулись из catch, транзакция закоммитила бы первую вставку.
     */
    @Transactional
    public void insertTwice(BloodUnitNumber number) {
        save(UUID.randomUUID(), number, "Первая вставка", null, null);
        save(UUID.randomUUID(), number, "Вторая вставка", null, null);
    }

    /**
     * Одна вставка. Репозиторий делает persist и flush, и если номер уже есть, база отказывает:
     * Spring превращает это в DataIntegrityViolationException, а мы бросаем свою DuplicateBloodUnit.
     * Это unchecked-исключение, поэтому оно вылетает из метода с @Transactional, и Spring откатывает всё.
     */
    private void save(UUID id, BloodUnitNumber number, String title, BloodGroup bloodGroup, RhFactor rhFactor) {
        try {
            units.insert(id, number.value(), BloodUnitStatus.COLLECTED.name(), title,
                    bloodGroup == null ? null : bloodGroup.name(),
                    rhFactor == null ? null : rhFactor.name());
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateBloodUnit(number.value());
        }
    }
}
