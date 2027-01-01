package studio.mevera.imperat.command.cooldown;

import studio.mevera.imperat.context.CommandSource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/** Thread-safe, in-memory cooldowns keyed by {@link CommandSource#uuid()}. */
final class DefaultCooldownHandler<S extends CommandSource> implements CooldownHandler<S> {

    public static final DefaultCooldownHandler<?> NOOP_INSTANCE = new DefaultCooldownHandler<>(null);

    /** Lower bound between two sweeps of expired entries, so that short cooldowns don't sweep constantly. */
    private static final Duration MINIMUM_SWEEP_INTERVAL = Duration.ofMinutes(1);
    private static final Duration MAXIMUM_SWEEP_INTERVAL = Duration.ofDays(1);

    private final Map<UUID, Instant> lastTimeExecuted = new ConcurrentHashMap<>();
    private final AtomicReference<Instant> nextSweep = new AtomicReference<>(Instant.MIN);
    private final CooldownRecord cooldown;
    private final Clock clock;

    DefaultCooldownHandler(CooldownRecord cooldown) {
        this(cooldown, Clock.systemUTC());
    }

    DefaultCooldownHandler(CooldownRecord cooldown, Clock clock) {
        this.cooldown = cooldown;
        this.clock = clock;
    }

    @Override
    public Optional<Instant> tryAcquire(S source) {
        if (cooldown == null) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        sweepExpired(now);

        AtomicReference<Instant> blocking = new AtomicReference<>();
        lastTimeExecuted.compute(source.uuid(), (id, last) -> {
            if (last != null && isActive(last, now)) {
                blocking.set(last);
                return last;
            }
            return now;
        });
        return Optional.ofNullable(blocking.get());
    }

    @Override
    public boolean hasCooldown(S source) {
        if (cooldown == null) {
            return false;
        }
        Instant now = clock.instant();
        return lastTimeExecuted.computeIfPresent(source.uuid(), (id, last) -> isActive(last, now) ? last : null) != null;
    }

    @Override
    public void registerExecutionMoment(S source) {
        if (cooldown != null) {
            Instant now = clock.instant();
            sweepExpired(now);
            lastTimeExecuted.put(source.uuid(), now);
        }
    }

    @Override
    public Optional<CooldownRecord> getUsageCooldown() {
        return Optional.ofNullable(cooldown);
    }

    @Override
    public void removeCooldown(S source) {
        lastTimeExecuted.remove(source.uuid());
    }

    @Override
    public Optional<Instant> getLastTimeExecuted(S source) {
        return Optional.ofNullable(lastTimeExecuted.get(source.uuid()));
    }

    private boolean isActive(Instant last, Instant now) {
        // Not last.plus(...), which fails for a cooldown that never ends.
        return Duration.between(last, now).compareTo(cooldown.toDuration()) < 0;
    }

    private void sweepExpired(Instant now) {
        Instant due = nextSweep.get();
        if (now.isBefore(due)) {
            return;
        }
        Duration interval = cooldown.toDuration();
        if (interval.compareTo(MINIMUM_SWEEP_INTERVAL) < 0) {
            interval = MINIMUM_SWEEP_INTERVAL;
        } else if (interval.compareTo(MAXIMUM_SWEEP_INTERVAL) > 0) {
            interval = MAXIMUM_SWEEP_INTERVAL;
        }
        if (nextSweep.compareAndSet(due, now.plus(interval))) {
            lastTimeExecuted.values().removeIf(last -> !isActive(last, now));
        }
    }
}
