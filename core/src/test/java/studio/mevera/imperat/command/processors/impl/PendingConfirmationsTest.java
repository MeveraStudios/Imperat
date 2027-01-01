package studio.mevera.imperat.command.processors.impl;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.processors.impl.PendingConfirmations.Invocation;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** How long a question stays open, and who can answer it. */
class PendingConfirmationsTest {

    private static final Duration LIMIT = Duration.ofSeconds(15);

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
    private final PendingConfirmations pending = new PendingConfirmations(clock);
    private final TestImperat imperat = TestImperatConfig.builder().build();
    private final CommandPathway<TestCommandSource> pathway = pathway();
    private final UUID alex = UUID.randomUUID();

    private CommandPathway<TestCommandSource> pathway() {
        return CommandPathway.<TestCommandSource>builder().build(Command.create(imperat, "reset").build());
    }

    private Invocation reset(UUID source, String... arguments) {
        return new Invocation(pathway, source, List.of(arguments), String.join(" ", arguments), Map.of());
    }

    @Test
    void theQuestionIsOpenUntilTheTimeLimitIsOver() {
        assertThat(pending.confirm(reset(alex, "one"), LIMIT)).isFalse();
        clock.advance(LIMIT.minusMillis(1));
        assertThat(pending.confirm(reset(alex, "one"), LIMIT)).isTrue();

        assertThat(pending.confirm(reset(alex, "one"), LIMIT)).isFalse();
        clock.advance(LIMIT);
        assertThat(pending.confirm(reset(alex, "one"), LIMIT)).as("too late, which asks again").isFalse();
        clock.advance(LIMIT.minusMillis(1));
        assertThat(pending.confirm(reset(alex, "one"), LIMIT)).isTrue();
    }

    @Test
    void everythingThatMakesAnInvocationCounts() {
        var invocation = new Invocation(pathway, alex, List.of("one"), "one", Map.of("arena", "one"));
        pending.confirm(invocation, LIMIT);

        for (Invocation other : List.of(
                new Invocation(pathway(), alex, List.of("one"), "one", Map.of("arena", "one")),
                new Invocation(pathway, UUID.randomUUID(), List.of("one"), "one", Map.of("arena", "one")),
                new Invocation(pathway, alex, List.of("on", "e"), "one", Map.of("arena", "one")),
                new Invocation(pathway, alex, List.of("one"), "\"one\"", Map.of("arena", "one")),
                new Invocation(pathway, alex, List.of("one"), "one", Map.of("world", "one")))) {
            assertThat(pending.confirm(other, LIMIT)).as("%s", other).isFalse();
        }

        assertThat(pending.confirm(invocation, LIMIT)).isTrue();
    }

    @Test
    void questionsThatNobodyAnswersAreForgotten() {
        for (int i = 0; i < 100; i++) {
            pending.confirm(reset(UUID.randomUUID(), "one"), LIMIT);
        }
        pending.confirm(reset(alex, "one"), Duration.ofDays(1));
        assertThat(pending.size()).isEqualTo(101);

        clock.advance(LIMIT);
        pending.confirm(reset(alex, "two"), LIMIT);

        assertThat(pending.size()).isEqualTo(2);
        assertThat(pending.confirm(reset(alex, "one"), LIMIT)).isTrue();
        assertThat(pending.confirm(reset(alex, "two"), LIMIT)).isTrue();
        assertThat(pending.size()).isZero();
    }

    /** Adding such a time limit to a date fails. */
    @Test
    void aTimeLimitMayLastForever() {
        Duration forever = Duration.ofSeconds(Long.MAX_VALUE);
        assertThat(pending.confirm(reset(alex, "one"), forever)).isFalse();

        clock.advance(Duration.ofDays(3650));

        assertThat(pending.confirm(reset(alex, "one"), forever)).isTrue();
    }

    /** Each confirmation needs a question of its own, no matter how the calls overlap. */
    @RepeatedTest(20)
    void everyQuestionIsAnsweredOnce() throws Exception {
        int callers = 16;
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
                    return pending.confirm(reset(alex, "one"), LIMIT);
                }, executor));
            }

            assertThat(results.stream().filter(CompletableFuture::join)).hasSize(callers / 2);
            assertThat(pending.size()).isZero();
        } finally {
            executor.shutdownNow();
        }
    }
}
