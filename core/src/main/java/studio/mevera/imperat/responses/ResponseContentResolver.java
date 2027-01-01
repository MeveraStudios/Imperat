package studio.mevera.imperat.responses;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;

/**
 * Decides the text of every response, for example to answer each player in their own language:
 * <pre>{@code
 * builder.responseContentResolver((key, context, defaultText) ->
 *         translations.find(context.source(), key.getKey())); // null if there is no translation
 * }</pre>
 *
 * <p>It has the last word: whatever is registered for a key, with
 * {@link ResponseRegistry#registerResponse(ResponseKey, java.util.function.Supplier, String...) registerResponse} or
 * {@link ResponseRegistry#registerContextualResponse(ResponseKey, java.util.function.Function, String...)
 * registerContextualResponse}, arrives here as the default text. It is not asked about a key without a text, or if the
 * registered {@link java.util.function.Supplier} fails. So register a default text for your own keys.</p>
 *
 * <p>Placeholders such as {@code %input%} are still in the default text and are replaced in the returned text. The
 * {@link ResponseContentFetcher} of a response decides on which thread this runs; normally that is the thread of the
 * command. A fetcher that caches texts cannot be used together with a resolver, because the text can be another one for
 * the next source. If this fails, the failure is printed with the {@link studio.mevera.imperat.ThrowablePrinter} and
 * the source gets the default text.</p>
 *
 * @param <S> the command-source type
 * @since 4.5.0
 */
@FunctionalInterface
public interface ResponseContentResolver<S extends CommandSource> {

    /**
     * @param key         the key of the response
     * @param context     the context of the command, whose source receives the text
     * @param defaultText the text that is registered for the key
     * @return the text to send, or {@code null} for the default text
     */
    @Nullable String resolve(@NotNull ResponseKey key, @NotNull CommandContext<S> context, @NotNull String defaultText);
}
