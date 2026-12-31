package studio.mevera.imperat.smoke;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.providers.SuggestionProvider;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Answers later and on another thread, like a provider that queries a database. */
public final class AccountSuggestions implements SuggestionProvider<BukkitCommandSource> {

    @Override
    public List<String> provide(SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument) {
        return List.of("blocking");
    }

    @Override
    public CompletableFuture<List<String>> provideAsynchronously(
            SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument
    ) {
        return CompletableFuture.supplyAsync(
                () -> List.of("alice", "bob"), CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS)
        );
    }
}
