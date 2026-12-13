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
import bloodbank.domain.FinalStatusRule;
import bloodbank.domain.ForbiddenTransition;
import bloodbank.domain.HospitalNotifier;
import bloodbank.domain.InvalidInput;
import bloodbank.domain.MissingBloodUnit;
import bloodbank.domain.MissingUser;
import bloodbank.domain.RecipientMissing;
import bloodbank.domain.RhFactor;
import bloodbank.domain.Role;
import bloodbank.domain.RuleChain;
import bloodbank.domain.StatusHistoryRepository;
import bloodbank.domain.TransitionRule;
import bloodbank.domain.UnitLocked;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BloodUnitServiceTest {

    // порт и хранилища замоканы: ни базы, ни настоящего больничного сервера
    private final HospitalNotifier notifier = mock(HospitalNotifier.class);
    private final BloodUnitRepository units = mock(BloodUnitRepository.class);
    private final StatusHistoryRepository history = mock(StatusHistoryRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    private final BloodUnitService service = new BloodUnitService(
            new RuleChain(new TransitionRule(), new FinalStatusRule()), units, history, users, notifier, txManager);

    /** Пакет в таблице: нужен, чтобы сервис мог его прочитать (require) и проверить переход. */
    private BloodUnitId unitInStatus(BloodUnitStatus current, String recipient) {
        BloodUnitId id = BloodUnitId.newId();
        when(units.findById(id.value())).thenReturn(Optional.of(new BloodUnitView(
                id, new BloodUnitNumber("BU-2026-000001"), current, "Цельная кровь",
                BloodGroup.A, RhFactor.POSITIVE, recipient)));
        return id;
    }

    private BloodUnitId unitInStatus(BloodUnitStatus current) {
        return unitInStatus(current, "aidar");
    }

    private void userExists(String name, Role role) {
        when(users.findByUsername(name))
                .thenReturn(Optional.of(new AppUser(UUID.randomUUID(), name, "{bcrypt}hash", role)));
    }

    // ---------- выдача ----------

    @Test
    void issuingReleasedUnitWritesIssuedHistoryAndNotifiesHospital() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.RELEASED);
        when(units.updateStatus(id.value(), "RELEASED", "ISSUED")).thenReturn(1);

        BloodUnitView issued = service.issue(id, "chief");

        assertEquals(BloodUnitStatus.ISSUED, issued.status());
        verify(history).add(id.value(), BloodUnitStatus.RELEASED, BloodUnitStatus.ISSUED, "chief");
        verify(notifier).notifyIssued("BU-2026-000001");
    }

    // ---------- звонок больнице: побочный эффект ПОСЛЕ коммита ----------

    @Test
    void hospitalIsCalledOnlyAfterTheTransactionIsCommitted() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.RELEASED);
        when(units.updateStatus(id.value(), "RELEASED", "ISSUED")).thenReturn(1);

        service.issue(id, "chief");

        // порядок важен: сначала commit, потом звонок (иначе больница узнала бы о том, чего ещё нет в базе)
        InOrder order = inOrder(history, txManager, notifier);
        order.verify(history).add(id.value(), BloodUnitStatus.RELEASED, BloodUnitStatus.ISSUED, "chief");
        order.verify(txManager).commit(any());
        order.verify(notifier).notifyIssued("BU-2026-000001");
    }

    @Test
    void unavailableHospitalDoesNotUndoTheIssue() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.RELEASED);
        when(units.updateStatus(id.value(), "RELEASED", "ISSUED")).thenReturn(1);
        doThrow(new DownstreamUnavailable("больница не ответила", null)).when(notifier).notifyIssued(any());

        BloodUnitView issued = service.issue(id, "chief");

        assertEquals(BloodUnitStatus.ISSUED, issued.status());
        verify(txManager).commit(any());
        verify(txManager, never()).rollback(any());
    }

    @Test
    void rejectedByHospitalDoesNotUndoTheIssue() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.RELEASED);
        when(units.updateStatus(id.value(), "RELEASED", "ISSUED")).thenReturn(1);
        doThrow(new DownstreamRejected("больница отклонила запрос: 422")).when(notifier).notifyIssued(any());

        BloodUnitView issued = service.issue(id, "chief");

        assertEquals(BloodUnitStatus.ISSUED, issued.status());
        verify(txManager, never()).rollback(any());
    }

    @Test
    void ourOwnBugInTheNotifierAlsoDoesNotUndoTheIssue() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.RELEASED);
        when(units.updateStatus(id.value(), "RELEASED", "ISSUED")).thenReturn(1);
        doThrow(new IllegalStateException("наш баг")).when(notifier).notifyIssued(any());

        BloodUnitView issued = service.issue(id, "chief");

        assertEquals(BloodUnitStatus.ISSUED, issued.status());
        verify(txManager, never()).rollback(any());
    }

    @Test
    void failedIssueRollsBackAndNeverCallsTheHospital() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.RELEASED);
        when(units.updateStatus(id.value(), "RELEASED", "ISSUED")).thenReturn(0);

        assertThrows(ForbiddenTransition.class, () -> service.issue(id, "chief"));

        verify(txManager).rollback(any());
        verify(txManager, never()).commit(any());
        verifyNoInteractions(notifier);
    }

    @Test
    void issuingWithoutRecipientIsForbiddenAndNothingChanges() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.RELEASED, null);

        assertThrows(RecipientMissing.class, () -> service.issue(id, "chief"));

        verify(units, never()).updateStatus(any(), any(), any());
        verifyNoInteractions(history, notifier);
    }

    @Test
    void statusRulesAreCheckedBeforeTheRecipient() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.COLLECTED, null);

        assertThrows(ForbiddenTransition.class, () -> service.issue(id, "chief"));
    }

    @Test
    void issuingCollectedUnitIsForbiddenRowIsNotChangedAndHospitalIsNotNotified() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.COLLECTED);

        assertThrows(ForbiddenTransition.class, () -> service.issue(id, "chief"));

        verify(units, never()).updateStatus(any(), any(), any());
        verifyNoInteractions(history, notifier);
    }

    @Test
    void issuingAnAlreadyIssuedUnitIsForbiddenAndTheHospitalIsNotCalledAgain() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.ISSUED);

        assertThrows(ForbiddenTransition.class, () -> service.issue(id, "chief"));

        verify(units, never()).updateStatus(any(), any(), any());
        verifyNoInteractions(notifier);
    }

    @Test
    void ifSomeoneChangedTheStatusMeanwhileNothingIsOverwritten() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.RELEASED);
        // UPDATE ... WHERE status = 'RELEASED' ничего не нашёл: статус уже другой
        when(units.updateStatus(id.value(), "RELEASED", "ISSUED")).thenReturn(0);

        assertThrows(ForbiddenTransition.class, () -> service.issue(id, "chief"));

        verifyNoInteractions(history, notifier);
    }

    @Test
    void issuingAnUnknownUnitThrowsMissingBloodUnit() {
        BloodUnitId id = BloodUnitId.newId();
        when(units.findById(id.value())).thenReturn(Optional.empty());

        assertThrows(MissingBloodUnit.class, () -> service.issue(id, "chief"));
    }

    // ---------- другие переходы ----------

    @Test
    void sendToTestMovesCollectedToTestedAndWritesWho() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.COLLECTED);
        when(units.updateStatus(id.value(), "COLLECTED", "TESTED")).thenReturn(1);

        assertEquals(BloodUnitStatus.TESTED, service.sendToTest(id, "technician").status());

        verify(history).add(id.value(), BloodUnitStatus.COLLECTED, BloodUnitStatus.TESTED, "technician");
    }

    @Test
    void releaseMovesTestedToReleased() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.TESTED);
        when(units.updateStatus(id.value(), "TESTED", "RELEASED")).thenReturn(1);

        assertEquals(BloodUnitStatus.RELEASED, service.release(id, "technician").status());
    }

    @Test
    void releaseOfACollectedUnitIsForbidden() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.COLLECTED);

        assertThrows(ForbiddenTransition.class, () -> service.release(id, "technician"));

        verify(units, never()).updateStatus(any(), any(), any());
    }

    // ---------- создание и чтение ----------

    @Test
    void registerReturnsTheNewUnitAndWritesTheFirstHistoryRow() {
        BloodUnitId id = BloodUnitId.newId();
        BloodUnitNumber number = new BloodUnitNumber("BU-2026-000001");

        BloodUnitView created = service.register(id, number, "Первая заявка", "technician");

        assertEquals(new BloodUnitView(id, number, BloodUnitStatus.COLLECTED, "Первая заявка", null, null), created);
        verify(units).insert(id.value(), "BU-2026-000001", "COLLECTED", "Первая заявка", null, null);
        verify(history).add(id.value(), null, BloodUnitStatus.COLLECTED, "technician");
    }

    @Test
    void registerWithGroupAndRhPassesTheirWordsToTheRepository() {
        BloodUnitId id = BloodUnitId.newId();
        BloodUnitNumber number = new BloodUnitNumber("BU-2026-000001");

        BloodUnitView created = service.register(id, number, "Цельная кровь", BloodGroup.AB, RhFactor.NEGATIVE,
                "technician");

        assertEquals(BloodGroup.AB, created.bloodGroup());
        assertEquals(RhFactor.NEGATIVE, created.rhFactor());
        verify(units).insert(id.value(), "BU-2026-000001", "COLLECTED", "Цельная кровь", "AB", "NEGATIVE");
    }

    @Test
    void requireThrowsMissingBloodUnitWhenThereIsNoRow() {
        BloodUnitId id = BloodUnitId.newId();
        when(units.findById(id.value())).thenReturn(Optional.empty());

        assertThrows(MissingBloodUnit.class, () -> service.require(id));
    }

    // ---------- владелец ----------

    @Test
    void theOwnerReadsTheHistoryOfHisUnit() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.ISSUED, "aidar");
        when(history.findByUnit(id.value())).thenReturn(List.of());

        service.history(id, "aidar", false);

        verify(history).findByUnit(id.value());
    }

    @Test
    void aStrangerGetsNotFoundAndTheHistoryIsNeverRead() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.ISSUED, "aidar");

        assertThrows(MissingBloodUnit.class, () -> service.history(id, "dana", false));

        verifyNoInteractions(history);
    }

    @Test
    void aUnitWithoutRecipientBelongsToNobody() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.COLLECTED, null);

        assertThrows(MissingBloodUnit.class, () -> service.history(id, "dana", false));
    }

    @Test
    void staffReadAnyHistory() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.ISSUED, "aidar");

        service.history(id, "technician", true);

        verify(history).findByUnit(id.value());
    }

    // ---------- получатель ----------

    @Test
    void recipientNameIsCheckedWithoutCaseAndWrittenWithWhoAssigned() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.TESTED, null);
        userExists("aidar", Role.USER);
        when(units.assignRecipient(id.value(), "aidar", "chief")).thenReturn(1);

        service.assignRecipient(id, "AIDAR", "chief");

        verify(units).assignRecipient(id.value(), "aidar", "chief");
    }

    @Test
    void aStaffMemberCannotBeARecipient() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.TESTED, null);
        userExists("lab1", Role.LAB_TECHNICIAN);

        assertThrows(InvalidInput.class, () -> service.assignRecipient(id, "lab1", "chief"));

        verify(units, never()).assignRecipient(any(), any(), any());
    }

    @Test
    void anUnknownRecipientIsNotFound() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.TESTED, null);

        assertThrows(MissingUser.class, () -> service.assignRecipient(id, "ghost", "chief"));
    }

    @Test
    void theRecipientOfAFinishedUnitCannotBeChanged() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.ISSUED, "aidar");
        userExists("dana", Role.USER);
        when(units.assignRecipient(id.value(), "dana", "chief")).thenReturn(0);

        assertThrows(UnitLocked.class, () -> service.assignRecipient(id, "dana", "chief"));
    }

    // ---------- изменение и удаление ----------

    @Test
    void patchKeepsTheFieldsThatWereNotSent() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.COLLECTED);
        when(units.updateDescription(id.value(), "новое", "A", "POSITIVE")).thenReturn(1);

        service.patch(id, "новое", null, null, "technician");

        verify(units).updateDescription(id.value(), "новое", "A", "POSITIVE");
    }

    @Test
    void replaceClearsTheFieldsThatWereNotSent() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.COLLECTED);
        when(units.updateDescription(id.value(), "новое", null, null)).thenReturn(1);

        service.replace(id, "новое", null, null, "technician");

        verify(units).updateDescription(id.value(), "новое", null, null);
    }

    @Test
    void emptyPatchAndBlankTitleAreRefused() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.COLLECTED);

        assertThrows(InvalidInput.class, () -> service.patch(id, null, null, null, "technician"));
        assertThrows(InvalidInput.class, () -> service.patch(id, "   ", null, null, "technician"));

        verify(units, never()).updateDescription(any(), any(), any(), any());
    }

    @Test
    void aFrozenUnitCannotBeEditedOrDeleted() {
        BloodUnitId id = unitInStatus(BloodUnitStatus.RELEASED);
        // репозиторий отвечает 0: в этом статусе ничего не изменено

        assertThrows(UnitLocked.class, () -> service.replace(id, "x", null, null, "technician"));
        assertThrows(UnitLocked.class, () -> service.delete(id, "chief"));
    }
}
