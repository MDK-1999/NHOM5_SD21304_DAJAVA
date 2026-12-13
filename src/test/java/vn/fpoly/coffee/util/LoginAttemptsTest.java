package vn.fpoly.coffee.util;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class LoginAttemptsTest {
    private final AtomicLong now = new AtomicLong();
    private final LoginAttempts limit = new LoginAttempts(now::get, Duration.ofNanos(10), 2, 2);

    @Test void failuresAndInFlightChecksShareTheLimit() {
        try (var first = limit.reserve("one"); var second = limit.reserve("one")) {
            first.failed();
            assertEquals(429, assertThrows(ApiProblem.class, () -> limit.reserve("one")).status());
        }
        try (var last = limit.reserve("one")) { last.failed(); }
        assertThrows(ApiProblem.class, () -> limit.reserve("one"));
        limit.reserve("two").close();
    }

    @Test void oldCompletionCannotReleaseANewWindow() {
        var slow = limit.reserve("one");
        now.set(10);
        limit.reserve("one").failed();
        limit.reserve("one").failed();
        slow.close();
        assertThrows(ApiProblem.class, () -> limit.reserve("one"));
        now.set(20);
        limit.reserve("one").close();
    }

    @Test void boundsTheNumberOfClientsWithoutEvictingFailures() {
        limit.reserve("one").failed();
        limit.reserve("two").failed();
        assertThrows(ApiProblem.class, () -> limit.reserve("three"));
        now.set(10);
        limit.reserve("three").close();
    }
}
