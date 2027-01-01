package studio.mevera.imperat.context;

import org.jetbrains.annotations.ApiStatus;

/**
 * How a token was quoted in the typed line.
 *
 * @since 4.5.0
 */
@ApiStatus.Internal
public enum QuoteStyle {
    /** The token was typed without quotes around it. */
    NONE,
    SINGLE,
    DOUBLE,
    /** The typed line is not known, because the input was changed or was not made from a line. */
    UNKNOWN
}
