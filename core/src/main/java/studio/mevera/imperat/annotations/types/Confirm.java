package studio.mevera.imperat.annotations.types;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.concurrent.TimeUnit;

/**
 * Asks before a dangerous command runs. The first run of the command only tells the source to confirm, and running
 * the same command again within the time limit executes it:
 *
 * <pre>{@code
 * @SubCommand("reset")
 * @Confirm(value = 15, unit = TimeUnit.SECONDS)
 * public void reset(Player sender, Arena arena) {...}
 * }</pre>
 *
 * <p>It is the same command if it has the same usage and the same arguments, exactly as they were typed. So
 * {@code /arena reset one} does not confirm {@code /arena reset two}, and a {@link Shortcut} does not confirm the command
 * it stands for. Other commands in between change nothing. A confirmation counts once: the next run asks again.</p>
 *
 * <p>The source is only asked about a command that could run, so a missing permission, an argument that is not valid or a
 * running {@link Cooldown} is reported instead. Command processors and the
 * {@link studio.mevera.imperat.events.types.CommandPostProcessEvent CommandPostProcessEvent} come before the question too.
 * They can prevent it, and see both runs. The cooldown starts when the command is confirmed.</p>
 *
 * <p>The message is the response {@link studio.mevera.imperat.responses.ResponseKey#CONFIRMATION_REQUIRED}. The run that
 * asks {@linkplain studio.mevera.imperat.context.ExecutionResult#hasFailed() has failed}, with a
 * {@link studio.mevera.imperat.exception.ResponseException ResponseException} of that key as its error.</p>
 *
 * <p>Every source has to confirm, also the console. Sources are told apart by their
 * {@linkplain studio.mevera.imperat.context.CommandSource#uuid() uuid}. So the console and the command blocks of a Bukkit
 * server can confirm for each other, and a Discord member can confirm in another server than the one where they were asked.
 * What waits for a confirmation is only kept in memory.</p>
 *
 * @see studio.mevera.imperat.command.CommandPathway.Builder#confirm(long, TimeUnit)
 * @since 4.5.0
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Confirm {

    /**
     * @return how long the source can confirm the command, which has to be more than zero
     */
    long value() default 30;

    /**
     * @return the unit of {@link #value()}
     */
    TimeUnit unit() default TimeUnit.SECONDS;

    /**
     * @return the permission to run the command without being asked, empty if there is none
     */
    String permission() default "";
}
