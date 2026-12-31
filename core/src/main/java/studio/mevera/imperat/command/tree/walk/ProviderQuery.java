package studio.mevera.imperat.command.tree.walk;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.providers.DelegatingSuggestionProvider;
import studio.mevera.imperat.providers.SuggestionProvider;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Asks suggestion providers without waiting for them.
 *
 * <p>A provider that overrides {@link SuggestionProvider#provideAsynchronously} is asked through it and may answer
 * later, on any thread. Every other provider answers right away through {@link SuggestionProvider#provide}, on the
 * calling thread. The method it inherits would call {@code provide} as well, but on another thread each time. The
 * providers behind a {@link DelegatingSuggestionProvider} are asked in the same way, each on its own.</p>
 */
final class ProviderQuery {

    /** Computed once per class, and does not keep the class of a disabled plugin loaded. */
    private static final ClassValue<Boolean> ANSWERS_LATER = new ClassValue<>() {
        @Override
        protected Boolean computeValue(@NotNull Class<?> providerType) {
            try {
                return providerType.getMethod("provideAsynchronously", SuggestionContext.class, Argument.class)
                               .getDeclaringClass() != SuggestionProvider.class;
            } catch (NoSuchMethodException | LinkageError uninspectable) {
                // One of its public methods names a class that is missing at runtime, e.g. that of another plugin.
                return false;
            }
        }
    };

    private ProviderQuery() {
    }

    /** What {@code provider} suggests, which is nothing if there is no provider or it answers {@code null}. */
    static <S extends CommandSource> @NotNull CompletableFuture<List<String>> ask(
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
        if (!ANSWERS_LATER.get(provider.getClass())) {
            return CompletableFuture.completedFuture(orNothing(provider.provide(context, argument)));
        }
        CompletableFuture<List<String>> answer = provider.provideAsynchronously(context, argument);
        return answer == null ? nothing() : answer.thenApply(ProviderQuery::orNothing);
    }

    static CompletableFuture<List<String>> nothing() {
        return CompletableFuture.completedFuture(Collections.emptyList());
    }

    private static List<String> orNothing(@Nullable List<String> suggestions) {
        return suggestions == null ? Collections.emptyList() : suggestions;
    }
}
