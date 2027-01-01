package studio.mevera.imperat.providers;

import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.suggestions.Suggestion;
import studio.mevera.imperat.command.suggestions.SuggestionTasks;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.SuggestionContext;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * A {@link SuggestionProvider} that explains what it suggests. Everything that takes a provider also takes this one.
 *
 * <pre>{@code
 * public final class KitSuggestions implements TooltipSuggestionProvider<BukkitCommandSource> {
 *
 *     @Override
 *     public List<Suggestion> provideSuggestions(
 *             SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument
 *     ) {
 *         return List.of(Suggestion.of("archer", "A bow and 64 arrows"), Suggestion.of("miner", "An iron pickaxe"));
 *     }
 * }
 * }</pre>
 *
 * <p>This is the only method to implement. The others derive from it. A provider that takes time also overrides
 * {@link #provideSuggestionsAsynchronously}, and no other method.</p>
 *
 * <p>An existing {@link SuggestionProvider} that overrides {@link #provideAsynchronously} has to move that work to
 * {@link #provideSuggestionsAsynchronously} when it becomes one with tooltips. Imperat never asks the old method of such
 * a provider, and would run {@link #provideSuggestions} instead.</p>
 *
 * @param <S> the command source type
 * @see SuggestionProvider#withTooltips
 * @since 4.5.0
 */
@FunctionalInterface
public interface TooltipSuggestionProvider<S extends CommandSource> extends SuggestionProvider<S> {

    @Override
    List<Suggestion> provideSuggestions(SuggestionContext<S> context, Argument<S> argument);

    /** The values of {@link #provideSuggestions}. */
    @Override
    default List<String> provide(SuggestionContext<S> context, Argument<S> argument) {
        return Suggestion.toValues(provideSuggestions(context, argument));
    }

    @Override
    default CompletableFuture<List<Suggestion>> provideSuggestionsAsynchronously(SuggestionContext<S> context, Argument<S> argument) {
        return SuggestionTasks.start(context == null ? null : context.imperatConfig(), () -> provideSuggestions(context, argument));
    }

    /** The values of {@link #provideSuggestionsAsynchronously}, which is the method to override instead of this one. */
    @Override
    default CompletableFuture<List<String>> provideAsynchronously(SuggestionContext<S> context, Argument<S> argument) {
        return provideSuggestionsAsynchronously(context, argument).thenApply(Suggestion::toValues);
    }
}
