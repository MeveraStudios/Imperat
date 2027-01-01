package studio.mevera.imperat.command.cooldown;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.tests.TestCommandSource;

/** CON-01: one acquisition per cooldown window, keyed by the source's UUID. */
class AtomicCooldownTest {

    private static final class MutableClock extends Clock {

        private Instant now = Instant.parse("2026-01-01T00:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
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

    private final MutableClock clock = new MutableClock();
    private final CooldownHandler<TestCommandSource> handler =
            new DefaultCooldownHandler<>(new CooldownRecord(10, TimeUnit.SECONDS, null), clock);

    private static TestCommandSource source(String name, UUID uuid) {
        return new TestCommandSource(System.out) {
            @Override
            public String name() {
                return name;
            }

            @Override
            public UUID uuid() {
                return uuid;
            }
        };
    }

    @RepeatedTest(20)
    void onlyOneOfManyConcurrentCallersAcquires() throws Exception {
        int callers = 16;
        var source = source("alex", UUID.randomUUID());
        var executor = Executors.newFixedThreadPool(callers);
        try {
            var barrier = new CyclicBarrier(callers);
            List<CompletableFuture<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                results.add(CompletableFuture.supplyAsync(() -> {
                    try {
                        barrier.await(10, TimeUnit.SECONDS);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                    return handler.tryAcquire(source).isEmpty();
                }, executor));
            }

            long acquired = results.stream().filter(CompletableFuture::join).count();

            assertThat(acquired).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void reportsTheBlockingExecutionAndAllowsAgainAfterExpiry() {
        var source = source("alex", UUID.randomUUID());
        var first = clock.instant();
        assertThat(handler.tryAcquire(source)).isEmpty();

        clock.advance(Duration.ofSeconds(9));
        assertThat(handler.tryAcquire(source)).contains(first);

        clock.advance(Duration.ofSeconds(1));
        assertThat(handler.tryAcquire(source)).isEmpty();
    }

    @Test
    void theUuidIdentifiesTheSourceNotTheName() {
        var id = UUID.randomUUID();
        handler.tryAcquire(source("alex", id));

        assertThat(handler.tryAcquire(source("renamed", id))).isPresent();
        assertThat(handler.tryAcquire(source("alex", UUID.randomUUID()))).isEmpty();
    }

    @Test
    void expiredEntriesOfIdleSourcesAreDropped() {
        var idle = source("idle", UUID.randomUUID());
        handler.tryAcquire(idle);

        clock.advance(Duration.ofMinutes(5));
        handler.tryAcquire(source("other", UUID.randomUUID()));

        assertThat(handler.getLastTimeExecuted(idle)).isEmpty();
    }

    /** Adding such a cooldown to a date fails. It is how a command that may be used once can be declared. */
    @Test
    void aCooldownMayLastForever() {
        CooldownHandler<TestCommandSource> once =
                new DefaultCooldownHandler<>(new CooldownRecord(Long.MAX_VALUE, TimeUnit.SECONDS, null), clock);
        var source = source("alex", UUID.randomUUID());
        var first = clock.instant();
        assertThat(once.tryAcquire(source)).isEmpty();

        clock.advance(Duration.ofDays(3650));

        assertThat(once.tryAcquire(source)).contains(first);
        assertThat(once.hasCooldown(source)).isTrue();
    }
}
