package studio.mevera.imperat.responses;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.placeholders.PlaceholderDataProvider;

import java.util.concurrent.CompletableFuture;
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
     * registry.registerContextualResponse(ResponseKey.INVALID_NUMBER_FORMAT,
     *         (CommandContext<BukkitCommandSource> context) -> translations.get(context.source(), "invalid.number"));
     * }</pre>
     *
     * <p>Placeholders are replaced in the text afterwards, as in any other. If the function returns {@code null} or
     * fails, the source gets the default text: the last one that was registered for the key with a {@link Supplier},
     * such as the text that Imperat brings along. A function that was registered for the key before is not asked. A
     * failure is also printed with the {@link studio.mevera.imperat.ThrowablePrinter}. For a key of your own, register
     * a default text first with {@link #registerResponse(ResponseKey, Supplier, String...)}. Without one, nothing is
     * sent then, and that is printed.</p>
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
     *                       {@link #loadDefaultContentFetcher()}. It must not cache the text, which can be another one
     *                       for the next source. If the fetcher itself fails, nothing is sent.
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
     * Sends the response that is registered for a key to the source of a command. If that fails, at once or later, the
     * failure is printed with the {@link studio.mevera.imperat.ThrowablePrinter}. This never throws it, so that it does
     * not take the place of the error that the response is about.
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
        CompletableFuture<Void> sent;
        try {
            sent = response.sendContent(context, placeholders);
        } catch (Throwable failure) {
            sent = CompletableFuture.failedFuture(failure);
        }
        if (sent == null) {
            // Nobody used to look at what a subclass of Response returns.
            return CompletableFuture.completedFuture(null);
        }
        return sent.exceptionally(failure -> {
            context.imperatConfig().getThrowablePrinter().print(Response.causeOf(failure));
            return null;
        });
    }

}
