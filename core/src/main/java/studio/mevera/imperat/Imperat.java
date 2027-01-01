package studio.mevera.imperat;


import java.util.concurrent.CompletionStage;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.returns.ReturnResolver;
import studio.mevera.imperat.command.suggestions.Suggestion;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionResult;
import studio.mevera.imperat.events.EventListener;
import studio.mevera.imperat.events.EventPublisher;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Represents the class that handles all
 * commands' registrations and executions
 * It also caches the settings that the user can
 * change or modify in the api.
 *
 * @param <S> the command sender valueType
 */
@ApiStatus.AvailableSince("1.0.0")
public non-sealed interface Imperat<S extends CommandSource> extends AnnotationInjector<S>, CommandRegistrar<S>, SourceWrapper<S>,
                                                                      EventListener,
                                                                      EventPublisher {


    /**
     * @return the platform of the module
     */
    Object getPlatform();

    /**
     * Tears down the platform side of this instance.
     *
     * <p>This is for Imperat's own lifecycle handling and its maintainers.
     * Plugins and applications are not meant to call it.</p>
     */
    void shutdownPlatform();

    /**
     * The config for imperat
     *
     * @return the config holding all variables.
     */
    @NotNull ImperatConfig<S> config();

    /**
     * Dispatches and executes a command using {@link CommandContext} only
     *
     * @param context the context
     * @return the usage match setResult
     */
    @NotNull ExecutionResult<S> execute(@NotNull CommandContext<S> context) throws Throwable;

    /**
     * Dispatches and executes a command with certain raw arguments
     * using {@link Command}
     *
     * @param source   the sender/executor of this command
     * @param command  the command object to execute
     * @param rawInput the command's args input
     * @return the usage match setResult
     */
    @NotNull ExecutionResult<S> execute(
            @NotNull S source, @NotNull Command<S> command,
            @NotNull String commandName, @NotNull String... rawInput);

    /**
     * Dispatches and executes a command with certain raw arguments
     *
     * @param sender      the sender/executor of this command
     * @param commandName the name of the command to execute
     * @param rawInput    the command's args input
     * @return the usage match setResult
     */
    @NotNull ExecutionResult<S> execute(@NotNull S sender, @NotNull String commandName, @NotNull String[] rawInput);

    /**
     * Dispatches and executes a command with certain raw arguments
     *
     * @param sender         the sender/executor of this command
     * @param commandName    the name of the command to execute
     * @param rawArgsOneLine the command's args input on ONE LINE
     * @return the usage match setResult
     */
    @NotNull ExecutionResult<S> execute(@NotNull S sender, @NotNull String commandName, @NotNull String rawArgsOneLine);

    /**
     * Dispatches the full command-line
     *
     * @param sender      the source/sender of the command
     * @param commandLine the command line to dispatch
     * @return the usage match setResult
     */
    @NotNull ExecutionResult<S> execute(@NotNull S sender, @NotNull String commandLine);

    /*
     * Asynchronous counterparts of execute(...). The stage completes once the handler has
     * finished, with the same result and error handling as the synchronous method. An unknown
     * command completes the stage exceptionally. Cancelling the stage does not stop a handler.
     */

    /**
     * Executes a command and tells when its handler has finished. An annotated method that returns a
     * {@link CompletionStage} has finished when that stage completes, and a suspending Kotlin function when
     * it has run to its end.
     *
     * <p>If the stage fails or is cancelled, the handler has failed: the result holds the cause, and the usual
     * error handling runs once, on the thread that completed the stage. It does not run if a
     * {@link ReturnResolver} deals with the stage. If the stage never completes, neither does the one that
     * this method returns.</p>
     *
     * <p>{@link #execute(CommandContext)} does not wait for the stage, and its result tells nothing about it. A
     * failure of the stage goes to the error handling all the same.</p>
     *
     * @param context the context of the command
     * @return a stage that completes with the result once the handler has finished
     */
    default @NotNull CompletionStage<ExecutionResult<S>> executeAsync(@NotNull CommandContext<S> context) {
        throw new UnsupportedOperationException("Asynchronous execution is not supported by " + getClass().getName());
    }

    default @NotNull CompletionStage<ExecutionResult<S>> executeAsync(@NotNull S source, @NotNull Command<S> command, @NotNull String commandName, String[] rawInput) {
        throw new UnsupportedOperationException("Asynchronous execution is not supported by " + getClass().getName());
    }

    default @NotNull CompletionStage<ExecutionResult<S>> executeAsync(@NotNull S sender, @NotNull String commandName, @NotNull String[] rawInput) {
        throw new UnsupportedOperationException("Asynchronous execution is not supported by " + getClass().getName());
    }

    default @NotNull CompletionStage<ExecutionResult<S>> executeAsync(@NotNull S sender, @NotNull String commandName, @NotNull String rawArgsOneLine) {
        throw new UnsupportedOperationException("Asynchronous execution is not supported by " + getClass().getName());
    }

    default @NotNull CompletionStage<ExecutionResult<S>> executeAsync(@NotNull S sender, @NotNull String commandLine) {
        throw new UnsupportedOperationException("Asynchronous execution is not supported by " + getClass().getName());
    }

    /**
     * @param sender          the sender writing the command
     * @param fullCommandLine the full command line
     * @return the suggestions at the current position
     */
    CompletableFuture<List<String>> autoComplete(@NotNull S sender, @NotNull String fullCommandLine);

    /**
     * The suggestions of {@link #autoComplete} with their tooltips, for a platform that can show them. Most suggestions
     * have none, see {@link studio.mevera.imperat.providers.TooltipSuggestionProvider}.
     *
     * <p>Platforms with tooltips call this method and not {@link #autoComplete}. A subclass of {@link BaseImperat} that
     * overrides {@link #autoComplete}, for example to change the command line, needs to override this one as well.</p>
     *
     * @param sender          the sender writing the command
     * @param fullCommandLine the full command line
     * @return the suggestions at the current position
     * @since 4.5.0
     */
    default @NotNull CompletableFuture<List<Suggestion>> autoCompleteWithTooltips(@NotNull S sender, @NotNull String fullCommandLine) {
        return autoComplete(sender, fullCommandLine).thenApply(Suggestion::fromValues);
    }

    /**
     * Debugs all registered commands and their usages.
     */
    void debug();

}
