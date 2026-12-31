package studio.mevera.imperat.command;

import org.jetbrains.annotations.ApiStatus;
import studio.mevera.imperat.Imperat;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.exception.CommandException;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * This class represents the execution/action of this command that's triggered when
 * the sender asks for this command to be executed.
 *
 * @param <S> the command sender valueType
 */
@ApiStatus.AvailableSince("1.0.0")
public interface CommandExecution<S extends CommandSource> {

    /**
     * Shared no-op execution singleton. A single instance (rather than a fresh
     * lambda per call) so callers can detect "no execution was ever supplied"
     * by identity — see {@link CommandPathway#isExecutable()}.
     */
    @ApiStatus.Internal
    CommandExecution<CommandSource> EMPTY = (source, context) -> {
    };

    @SuppressWarnings("unchecked")
    static <S extends CommandSource> CommandExecution<S> empty() {
        // Safe: the no-op body never touches the source, so narrowing the
        // source type parameter cannot misbehave.
        return (CommandExecution<S>) EMPTY;
    }

    /**
     * Executes the command's actions
     *
     * @param source  the source/sender of this command
     * @param context the context of the command
     */
    void execute(final S source, final ExecutionContext<S> context) throws CommandException;

    /**
     * Executes the command's actions and tells when they have finished. Imperat calls this instead of
     * {@link #execute} for {@link Imperat#executeAsync(CommandContext) Imperat.executeAsync}.
     *
     * <p>The default suits actions that have finished when {@link #execute} returns. Override both
     * methods for actions that go on after that. A failure of the returned stage is for the caller to
     * report, while {@link #execute} has to report it itself.</p>
     *
     * @param source  the source/sender of this command
     * @param context the context of the command
     * @return a stage that completes when the actions have finished
     * @since 4.5.0
     */
    default CompletionStage<Void> executeAsync(final S source, final ExecutionContext<S> context) throws CommandException {
        execute(source, context);
        return CompletableFuture.completedFuture(null);
    }

}
