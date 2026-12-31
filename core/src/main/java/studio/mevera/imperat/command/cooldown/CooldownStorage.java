package studio.mevera.imperat.command.cooldown;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.ConfigBuilder;
import studio.mevera.imperat.annotations.types.Async;
import studio.mevera.imperat.annotations.types.Cooldown;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.exception.CommandExceptionHandler;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Keeps when the cooldowns of {@link Cooldown} and
 * {@link CommandPathway.Builder#cooldown(long, TimeUnit)} end, for example in a database, so that they
 * survive a restart or count for several servers. It is set with
 * {@link ConfigBuilder#cooldownStorage(CooldownStorage)}. Without one, they are kept in memory.
 *
 * <p>A cooldown is running while the current moment is before its end. One that is running keeps its end
 * when the duration in the code changes.</p>
 *
 * <p>{@link #tryAcquire} has to check and write in one step, or two calls at the same time could both get
 * through. In SQL one statement does that, here for PostgreSQL and SQLite with the primary key
 * {@code (source, pathway)}:</p>
 * <pre>{@code
 * public Optional<Instant> tryAcquire(CooldownKey key, Instant now, Duration duration) {
 *     int written = database.update("""
 *             INSERT INTO cooldowns (source, pathway, ends_at) VALUES (?, ?, ?)
 *             ON CONFLICT (source, pathway) DO UPDATE SET ends_at = excluded.ends_at
 *             WHERE cooldowns.ends_at <= ?""",
 *             key.source(), key.pathway(), now.plus(duration).toEpochMilli(), now.toEpochMilli());
 *     // Never empty for a source that was turned away, even if the cooldown has ended since.
 *     return written == 1 ? Optional.empty() : getEnd(key).or(() -> Optional.of(now));
 * }
 * }</pre>
 * <p>In Redis 7 it is {@code SET key end NX GET PX millis}, which returns the end that was already there.</p>
 *
 * <p><b>Threads:</b> Imperat calls the storage on the thread that executes the command, which waits for
 * it. That is also so for {@link Async} pathways, as only their handler runs elsewhere, and on a Minecraft
 * server it is usually the main thread. Several threads may call the storage at once.</p>
 *
 * <p><b>Errors:</b> if a method throws, the command does not run, and the exception is handled like any
 * other error of the command: by a {@link CommandExceptionHandler} for its type, or else it is printed
 * and the source is told that an error occurred.</p>
 *
 * @see CooldownKey
 * @since 4.5.0
 */
public interface CooldownStorage {

    /**
     * Starts the cooldown, unless one is running. Of several calls at the same time, exactly one may
     * start it.
     *
     * @param key      the source and the pathway
     * @param now      the moment of this execution
     * @param duration how long the cooldown lasts, always more than zero
     * @return empty if this call started the cooldown, otherwise when the one that is running ends
     */
    @NotNull Optional<Instant> tryAcquire(@NotNull CooldownKey key, @NotNull Instant now, @NotNull Duration duration);

    /**
     * Starts the cooldown, also if one is running. This records the execution of a source that may
     * bypass the cooldown.
     *
     * @param key      the source and the pathway
     * @param now      the moment of this execution
     * @param duration how long the cooldown lasts, always more than zero
     */
    void start(@NotNull CooldownKey key, @NotNull Instant now, @NotNull Duration duration);

    /**
     * Looks a cooldown up for a plugin that asks {@link CooldownHandler#hasCooldown} or
     * {@link CooldownHandler#getLastTimeExecuted}. Executing a command does not need it.
     *
     * @param key the source and the pathway
     * @return when the cooldown ends. A cooldown that is over may be returned or left out.
     */
    @NotNull Optional<Instant> getEnd(@NotNull CooldownKey key);

    /**
     * Forgets the cooldown for a plugin that calls {@link CooldownHandler#removeCooldown}, so that the source
     * may execute the pathway again.
     *
     * @param key the source and the pathway
     */
    void remove(@NotNull CooldownKey key);
}
