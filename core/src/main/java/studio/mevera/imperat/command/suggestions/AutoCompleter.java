package studio.mevera.imperat.command.suggestions;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.Imperat;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.SuggestionContext;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Represents a class that's responsible for
 * Handling all auto-completion processes during
 * tab-completion per one command, regardless of the sender valueType
 */
@ApiStatus.AvailableSince("1.0.0")
public abstract class AutoCompleter<S extends CommandSource> {

    protected final Command<S> command;

    protected AutoCompleter(Command<S> command) {
        this.command = command;
    }

    public static <S extends CommandSource> AutoCompleter<S> createNative(Command<S> command) {
        return new NativeAutoCompleter<>(command);
    }

    /**
     * Starts a completion of Imperat's own completers on the suggestion executor, normally on another thread. That
     * thread walks the command tree and asks the providers, and is free again before those that answer asynchronously
     * have done so.
     */
    static CompletableFuture<List<Suggestion>> startAsync(
            SuggestionContext<?> context,
            Supplier<CompletableFuture<List<Suggestion>>> completion
    ) {
        return SuggestionTasks.start(context.imperatConfig(), completion).thenCompose(Function.identity());
    }

    public static @NotNull CompletionArg getLastArg(ArgumentInput argumentInput) {
        if (argumentInput.isEmpty()) {
            return CompletionArg.EMPTY;
        }
        return new CompletionArg(
                argumentInput.getLast(),
                argumentInput.size() - 1
        );
    }

    /**
     * Autocompletes an argument from the whole position of the
     * argument-raw input
     *
     * @param dispatcher the command dispatcher
     * @param sender     the sender writing the command
     * @param args       the args for raw input
     * @return the auto-completed results
     */
    public final CompletableFuture<List<String>> autoComplete(
            final Imperat<S> dispatcher,
            final S sender,
            final String label,
            final String[] args
    ) {
        StringBuilder builder = new StringBuilder();
        for (var a : args) {
            builder.append(a)
                    .append(" ");
        }
        if (!builder.isEmpty()) {
            builder.deleteCharAt(builder.length() - 1);
        }
        boolean endWithSpace = !builder.isEmpty() && builder.charAt(builder.length() - 1) == ' ';
        ArgumentInput queue = ArgumentInput.parseAutoCompletion(builder.toString(), endWithSpace);

        SuggestionContext<S> context = dispatcher.config().getContextFactory()
                                               .createSuggestionContext(dispatcher, sender, command, label, queue);

        return autoComplete(context).exceptionally((ex) -> {
            dispatcher.config()
                    .handleExecutionError(ex, context, AutoCompleter.class, "autoComplete(dispatcher, sender, args)");
            return Collections.emptyList();
        });
    }

    /**
     * Autocompletes an argument from the whole position of the
     * argument-raw input
     *
     * <p>An implementation that moves to another thread should use
     * {@link studio.mevera.imperat.ImperatConfig#getSuggestionExecutor()}, as Imperat's own ones do.</p>
     *
     * @param context the context for suggestions
     * @return the auto-completed results
     */
    public abstract CompletableFuture<List<String>> autoComplete(
            SuggestionContext<S> context
    );

    /**
     * Like {@link #autoComplete(SuggestionContext)}, but with the tooltips of the suggestions. Platforms that show
     * tooltips ask this method.
     *
     * <p>By default, these are the results of {@link #autoComplete(SuggestionContext)} without tooltips. An implementation
     * that overrides this method should suggest the same values in both, for example by leaving the other one with
     * {@code autoCompleteWithTooltips(context).thenApply(Suggestion::toValues)}.</p>
     *
     * @param context the context for suggestions
     * @return the auto-completed results
     * @see studio.mevera.imperat.command.tree.CommandTree#tabCompleteWithTooltips
     * @since 4.5.0
     */
    public CompletableFuture<List<Suggestion>> autoCompleteWithTooltips(SuggestionContext<S> context) {
        return autoComplete(context).thenApply(Suggestion::fromValues);
    }
}
