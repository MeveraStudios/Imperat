package studio.mevera.imperat.responses;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.placeholders.PlaceholderDataProvider;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;
import java.util.function.Supplier;

public interface ResponseRegistry {

    static ResponseRegistry createDefault() {
        return new ResponseRegistryImpl();
    }

    default ResponseContentFetcher loadDefaultContentFetcher() {
        return ResponseContentFetcher.blocking();
    }

    void registerResponse(Response response);

    default void registerResponse(
            ResponseKey key,
            Supplier<String> contentSupplier,
            ResponseContentFetcher contentFetcher,
            String... possiblePlaceholders
    ) {
        registerResponse(withPlaceholders(new Response(key, contentSupplier, contentFetcher), possiblePlaceholders));
    }

    default void registerResponse(
            ResponseKey key,
            Supplier<String> contentSupplier,
            String... possiblePlaceholders
    ) {
        registerResponse(
                key,
                contentSupplier,
                null,
                possiblePlaceholders
        );
    }

    /**
     * Registers a text that depends on who receives it, for example on the language of a player:
     * <pre>{@code
     * registry.registerContextualResponse(ResponseKey.INVALID_INTEGER,
     *         (CommandContext<BukkitCommandSource> context) -> translations.get(context.source(), "invalid.integer"));
     * }</pre>
     *
     * <p>Placeholders are replaced in the text afterwards, as in any other. If the function returns {@code null} or
     * fails, the source gets the default text: the one that was registered for the key before, such as the text that
     * Imperat brings along. A failure is also printed with the {@link studio.mevera.imperat.ThrowablePrinter}. For a
     * key of your own, register a default text first with {@link #registerResponse(ResponseKey, Supplier, String...)}.
     * Without one, nothing is sent then.</p>
     *
     * <p>To translate all responses in one place, set a {@link ResponseContentResolver} instead. If there are both, it
     * gets the text of this function and has the last word.</p>
     *
     * @param key                  the key of the response
     * @param content              computes the text from the context of the command
     * @param possiblePlaceholders the placeholders that the text may use. Those of the response that is replaced are
     *                             always possible.
     * @param <S>                  the source type of the {@link studio.mevera.imperat.ImperatConfig} of this registry
     * @since 4.5.0
     */
    default <S extends CommandSource> void registerContextualResponse(
            @NotNull ResponseKey key,
            @NotNull Function<? super CommandContext<S>, @Nullable String> content,
            String... possiblePlaceholders
    ) {
        registerContextualResponse(key, content, null, possiblePlaceholders);
    }

    /**
     * Like {@link #registerContextualResponse(ResponseKey, Function, String...)}, and decides where the text is
     * computed.
     *
     * @param contentFetcher runs the function and the {@link ResponseContentResolver}, for example
     *                       {@link ResponseContentFetcher#async()} if they wait for a database. {@code null} for
     *                       {@link #loadDefaultContentFetcher()}.
     * @since 4.5.0
     */
    default <S extends CommandSource> void registerContextualResponse(
            @NotNull ResponseKey key,
            @NotNull Function<? super CommandContext<S>, @Nullable String> content,
            @Nullable ResponseContentFetcher contentFetcher,
            String... possiblePlaceholders
    ) {
        registerResponse(withPlaceholders(Response.contextual(key, content, contentFetcher), possiblePlaceholders));
    }

    private static Response withPlaceholders(Response response, String... possiblePlaceholders) {
        response.addContextPlaceholders();
        for (String placeholder : possiblePlaceholders) {
            response.addPlaceholder(placeholder);
        }
        return response;
    }

    Response getResponse(ResponseKey key);

    /**
     * Sends the response that is registered for a key to the source of a command. If that fails, the failure is printed
     * with the {@link studio.mevera.imperat.ThrowablePrinter}.
     *
     * @param key          the key of the response
     * @param context      the context of the command
     * @param placeholders the values for the text, {@code null} if it needs none
     * @return completes normally when the response was sent, could not be sent or does not exist
     * @since 4.5.0
     */
    default @NotNull CompletableFuture<Void> sendResponse(
            @NotNull ResponseKey key,
            @NotNull CommandContext<?> context,
            @Nullable PlaceholderDataProvider placeholders
    ) {
        Response response = getResponse(key);
        if (response == null) {
            return CompletableFuture.completedFuture(null);
        }
        return response.sendContent(context, placeholders).exceptionally(failure -> {
            boolean wrapped = failure instanceof CompletionException && failure.getCause() != null;
            context.imperatConfig().getThrowablePrinter().print(wrapped ? failure.getCause() : failure);
            return null;
        });
    }

}
