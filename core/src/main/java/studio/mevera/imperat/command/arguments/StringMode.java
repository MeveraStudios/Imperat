package studio.mevera.imperat.command.arguments;

/**
 * How a {@code String} argument is read from the typed line. One word without quotes is accepted by every mode.
 *
 * @see studio.mevera.imperat.annotations.types.ReadAs
 * @since 4.5.0
 */
public enum StringMode {
    /** Words can be grouped with {@code "double"} or {@code 'single'} quotes. */
    ANY_QUOTED,
    /** Words can be grouped with {@code "double"} quotes only, single quotes around a value are an error. */
    DOUBLE_QUOTED_ONLY,
    /** Words can be grouped with {@code 'single'} quotes only, double quotes around a value are an error. */
    SINGLE_QUOTED_ONLY,
    /**
     * The rest of the line as it was typed, like {@link studio.mevera.imperat.annotations.types.Greedy}. This cannot
     * be the mode of the whole configuration.
     */
    GREEDY
}
