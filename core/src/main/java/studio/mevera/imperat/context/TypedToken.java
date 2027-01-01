package studio.mevera.imperat.context;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * One token of a typed line and its place in that line.
 *
 * @param value the token as arguments read it, without the quotes around it and with its escapes resolved
 * @param start where the token starts in the line, including an opening quote
 * @param end   where the token ends in the line, after a closing quote
 * @param quoteStyle the quotes that were around the token, since 4.6.0
 * @since 4.5.0
 */
@ApiStatus.Internal
public record TypedToken(@NotNull String value, int start, int end, @NotNull QuoteStyle quoteStyle) {

    /** A token without quotes around it. */
    public TypedToken(@NotNull String value, int start, int end) {
        this(value, start, end, QuoteStyle.NONE);
    }

}
