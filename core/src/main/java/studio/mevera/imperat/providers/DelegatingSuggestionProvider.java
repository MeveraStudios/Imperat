package studio.mevera.imperat.providers;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.SuggestionContext;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * A provider that passes the question on to other providers. Whether those answer right away or later is not known
 * from this one, so it leaves to the caller how each of them is asked.
 *
 * @param <S> the command source type
 * @since 4.5.0
 */
@ApiStatus.Internal
public interface DelegatingSuggestionProvider<S extends CommandSource> extends SuggestionProvider<S> {

    /**
     * Provides the suggestions of the other providers.
     *
     * @param query asks one of the other providers
     */
    @NotNull CompletableFuture<List<String>> provideWith(Query<S> query, SuggestionContext<S> context, Argument<S> argument);

    @Override
    default CompletableFuture<List<String>> provideAsynchronously(SuggestionContext<S> context, Argument<S> argument) {
        return provideWith(SuggestionProvider::provideAsynchronously, context, argument);
    }

    /**
     * A way to ask a provider.
     *
     * @param <S> the command source type
     * @since 4.5.0
     */
    @FunctionalInterface
    interface Query<S extends CommandSource> {

        CompletableFuture<List<String>> ask(SuggestionProvider<S> provider, SuggestionContext<S> context, Argument<S> argument);
    }
}
