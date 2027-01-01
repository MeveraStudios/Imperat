package studio.mevera.imperat.providers;

import org.jetbrains.annotations.ApiStatus;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.suggestions.Suggestion;
import studio.mevera.imperat.command.suggestions.SuggestionTasks;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.SuggestionContext;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Represents a suggestion providing interface
 * for an argument/parameter
 *
 * <p>To show a tooltip beside each suggestion, implement {@link TooltipSuggestionProvider} instead.</p>
 *
 * @param <S> the command-sender valueType
 * @see Argument
 */
@ApiStatus.AvailableSince("1.0.0")
public interface SuggestionProvider<S extends CommandSource> {

    static <S extends CommandSource> SuggestionProvider<S> staticSuggestions(List<String> results) {
        return new StaticSuggestionProvider<>(results);
    }

    static <S extends CommandSource> SuggestionProvider<S> staticSuggestions(String... results) {
        return staticSuggestions(Arrays.asList(results));
    }

    static <S extends CommandSource> SuggestionProvider<S> forCommand(Command<S> command) {
        return (context, argument) -> {
            List<String> list = new ArrayList<>(1 + command.aliases().size());
            list.add(command.getName());
            list.addAll(command.aliases());
            return list;
        };
    }

    /**
     * Turns a lambda into a provider that explains what it suggests, for methods that take any provider:
     *
     * <pre>{@code
     * Argument.<BukkitCommandSource>requiredText("kit").suggest(SuggestionProvider.withTooltips(
     *         (context, argument) -> List.of(Suggestion.of("archer", "A bow and 64 arrows"), Suggestion.of("miner"))));
     * }</pre>
     *
     * @param provider the provider
     * @return the same provider
     * @since 4.5.0
     */
    static <S extends CommandSource> SuggestionProvider<S> withTooltips(TooltipSuggestionProvider<S> provider) {
        return provider;
    }

    /**
     * Provides the suggestions right away, on the thread that completes the command. Which one that is can be changed
     * with {@link studio.mevera.imperat.ConfigBuilder#suggestionExecutor}.
     *
     * @param context   the context for suggestions
     * @param argument the argument of the value to complete
     * @return the auto-completed suggestions of the current argument
     */
    List<String> provide(SuggestionContext<S> context, Argument<S> argument);

    /**
     * Provides the suggestions later, for example when a database has answered. Override this method if finding
     * suggestions takes time: every completion then calls it instead of {@link #provide}, and does not keep a thread
     * waiting for the result. Do the work on another thread, not before returning the future.
     *
     * <p>Several providers may work at the same time for one completion, with the same context, which they should only
     * read. The suggestions appear when all of them have answered. If one of the futures fails, there are none, and
     * the failure is handled like an exception of {@link #provide}.</p>
     *
     * <p>Some platforms do block until the completion is there: Bukkit servers without Paper's asynchronous tab
     * completion ask for it on the main thread. Do not let the future depend on a task that runs on that thread, the
     * server would wait for itself.</p>
     *
     * <p>By default, this runs {@link #provide} on the executor that was set with
     * {@link studio.mevera.imperat.ConfigBuilder#suggestionExecutor}, which is another thread if none was set.</p>
     *
     * @param context   the context for suggestions
     * @param parameter the argument of the value to complete
     * @return the future suggestions of the current argument
     */
    default CompletableFuture<List<String>> provideAsynchronously(SuggestionContext<S> context, Argument<S> parameter) {
        return SuggestionTasks.start(context == null ? null : context.imperatConfig(), () -> provide(context, parameter));
    }

    /**
     * Provides the suggestions of {@link #provide} together with their tooltips. This is what Imperat asks for, unless
     * the provider answers asynchronously. By default, no suggestion has a tooltip.
     *
     * <p>A provider with tooltips should implement {@link TooltipSuggestionProvider}, where this is the only method to
     * implement. One that overrides {@link #provideAsynchronously} and wants to have tooltips needs to override
     * {@link #provideSuggestionsAsynchronously}, because Imperat does not ask this method then.</p>
     *
     * @param context  the context for suggestions
     * @param argument the argument of the value to complete
     * @return the suggestions for the current argument
     * @since 4.5.0
     */
    default List<Suggestion> provideSuggestions(SuggestionContext<S> context, Argument<S> argument) {
        return Suggestion.fromValues(provide(context, argument));
    }

    /**
     * Provides the suggestions with their tooltips later. What {@link #provideAsynchronously} says about threads and
     * failures applies here as well. If both methods are overridden, Imperat only asks this one.
     *
     * <p>By default, these are the suggestions of {@link #provideAsynchronously} if the provider overrides it, and
     * otherwise this runs {@link #provideSuggestions} on the executor that was set with
     * {@link studio.mevera.imperat.ConfigBuilder#suggestionExecutor}. An override of {@link #provideAsynchronously} must
     * therefore not call this method unless this one is overridden too: the two would call each other without end.</p>
     *
     * @param context  the context for suggestions
     * @param argument the argument of the value to complete
     * @return the future suggestions for the current argument
     * @since 4.5.0
     */
    default CompletableFuture<List<Suggestion>> provideSuggestionsAsynchronously(SuggestionContext<S> context, Argument<S> argument) {
        if (!ProviderOverrides.of(this).strings()) {
            return SuggestionTasks.start(context == null ? null : context.imperatConfig(), () -> provideSuggestions(context, argument));
        }
        CompletableFuture<List<String>> answer = provideAsynchronously(context, argument);
        return answer == null ? CompletableFuture.completedFuture(List.of()) : answer.thenApply(Suggestion::fromValues);
    }
}
