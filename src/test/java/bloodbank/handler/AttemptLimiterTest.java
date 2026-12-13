package bloodbank.handler;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Ограничитель попыток без Spring и без ожидания: часы в тесте можно "подвинуть". */
class AttemptLimiterTest {

    /** Часы, которые идут только когда тест скажет. */
    private static final class TestClock extends Clock {
        private Instant now = Instant.parse("2026-11-28T10:00:00Z");

        void forward(Duration time) {
            now = now.plus(time);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private final TestClock clock = new TestClock();
    private final AttemptLimiter limiter =
            new AttemptLimiter(clock, 5, Duration.ofMinutes(15), 5, Duration.ofHours(1));

    private void fail(String address, String name, int times) {
        for (int i = 0; i < times; i++) {
            limiter.startLogin(address, name);
        }
    }

    @Test
    void sixthLoginAttemptIsRefusedAndSaysWhenToRetry() {
        fail("10.0.0.1", "aidar", 5);

        TooManyAttempts refused = assertThrows(TooManyAttempts.class, () -> limiter.startLogin("10.0.0.1", "aidar"));

        assertEquals(900, refused.retryAfterSeconds());
    }

    @Test
    void theNameIsCountedWithoutCase() {
        fail("10.0.0.1", "aidar", 5);

        assertThrows(TooManyAttempts.class, () -> limiter.startLogin("10.0.0.1", "AIDAR"));
    }

    @Test
    void afterTheWindowLoginIsPossibleAgain() {
        fail("10.0.0.1", "aidar", 5);

        clock.forward(Duration.ofMinutes(15));

        assertDoesNotThrow(() -> limiter.startLogin("10.0.0.1", "aidar"));
    }

    @Test
    void anotherAddressIsNotLockedSoNobodyCanLockOutTheChief() {
        fail("10.0.0.1", "chief", 5);

        assertDoesNotThrow(() -> limiter.startLogin("10.0.0.2", "chief"));
    }

    @Test
    void successfulLoginForgetsTheFailures() {
        fail("10.0.0.1", "aidar", 4);
        limiter.startLogin("10.0.0.1", "aidar");
        limiter.loginSucceeded("10.0.0.1", "aidar");

        assertDoesNotThrow(() -> fail("10.0.0.1", "aidar", 5));
    }

    @Test
    void sixthRegistrationFromOneAddressIsRefusedForAnHour() {
        for (int i = 0; i < 5; i++) {
            limiter.registration("10.0.0.1");
        }

        assertThrows(TooManyAttempts.class, () -> limiter.registration("10.0.0.1"));
        assertDoesNotThrow(() -> limiter.registration("10.0.0.2"));
        clock.forward(Duration.ofHours(1));
        assertDoesNotThrow(() -> limiter.registration("10.0.0.1"));
    }
}
