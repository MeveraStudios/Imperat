package studio.mevera.imperat.command.tree.walk;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.suggestions.Suggestion;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.providers.DelegatingSuggestionProvider;
import studio.mevera.imperat.providers.ProviderOverrides;
import studio.mevera.imperat.providers.SuggestionProvider;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Asks suggestion providers without waiting for them.
 *
 * <p>A provider that overrides {@link SuggestionProvider#provideAsynchronously} or
 * {@link SuggestionProvider#provideSuggestionsAsynchronously} is asked through the latter and may answer later, on any
 * thread. Every other provider answers right away through {@link SuggestionProvider#provideSuggestions}, on the calling
 * thread. The method it inherits would call that one as well, but on another thread each time. The providers behind a
 * {@link DelegatingSuggestionProvider} are asked in the same way, each on its own.</p>
 */
final class ProviderQuery {

    private ProviderQuery() {
    }

    /** What {@code provider} suggests, which is nothing if there is no provider or it answers {@code null}. */
    static <S extends CommandSource> @NotNull CompletableFuture<List<Suggestion>> ask(
            @Nullable SuggestionProvider<S> provider,
            SuggestionContext<S> context,
            Argument<S> argument
    ) {
        if (provider == null) {
            return nothing();
        }
        if (provider instanceof DelegatingSuggestionProvider<S> delegating) {
            return delegating.provideWith(ProviderQuery::ask, context, argument).thenApply(ProviderQuery::orNothing);
        }
        if (!ProviderOverrides.of(provider).answersLater()) {
            return CompletableFuture.completedFuture(orNothing(provider.provideSuggestions(context, argument)));
        }
        CompletableFuture<List<Suggestion>> answer = provider.provideSuggestionsAsynchronously(context, argument);
        return answer == null ? nothing() : answer.thenApply(ProviderQuery::orNothing);
    }

    static CompletableFuture<List<Suggestion>> nothing() {
        return CompletableFuture.completedFuture(Collections.emptyList());
    }

    private static List<Suggestion> orNothing(@Nullable List<Suggestion> suggestions) {
        return suggestions == null ? Collections.emptyList() : suggestions;
    }
}
