package studio.mevera.imperat.responses;

import studio.mevera.imperat.util.Keyed;

public interface ResponseKey extends Keyed<String> {

    // Parse exceptions
    ResponseKey INVALID_BOOLEAN = () -> "args.parsing.invalid-boolean";
    ResponseKey INVALID_ENUM = () -> "args.parsing.invalid-enum";
    ResponseKey INVALID_NUMBER_FORMAT = () -> "args.parsing.invalid-number-format";
    ResponseKey INVALID_CHARACTER = () -> "args.parsing.invalid-character";
    ResponseKey INVALID_MAP_ENTRY_FORMAT = () -> "args.parsing.invalid-map-entry-format";
    ResponseKey INVALID_UUID = () -> "args.parsing.invalid-uuid";
    ResponseKey VALUE_OUT_OF_CONSTRAINT = () -> "args.parsing.value-out-of-constraint";
    ResponseKey INVALID_DECIMAL = () -> "args.parsing.invalid-decimal";
    ResponseKey INVALID_INTEGER = () -> "args.parsing.invalid-integer";
    ResponseKey INVALID_LITERAL = () -> "args.parsing.invalid-literal";
    ResponseKey INVALID_DURATION = () -> "args.parsing.invalid-duration";
    ResponseKey INVALID_INSTANT = () -> "args.parsing.invalid-instant";
    ResponseKey INVALID_DATE = () -> "args.parsing.invalid-date";
    ResponseKey INVALID_DATE_TIME = () -> "args.parsing.invalid-date-time";
    ResponseKey INVALID_PATH = () -> "args.parsing.invalid-path";
    ResponseKey INVALID_REGEX = () -> "args.parsing.invalid-regex";
    ResponseKey INVALID_URI = () -> "args.parsing.invalid-uri";
    ResponseKey INVALID_INPUT_NATIVE = () -> "args.parsing.invalid-input-native";
    /**
     * A type derived with {@code ArgumentType.map} has no value for the input. Placeholders: {@code %input%} and
     * {@code %value_type%}, the simple name of the class the input should have been turned into.
     *
     * @since 4.5.0
     */
    ResponseKey UNKNOWN_VALUE = () -> "args.parsing.unknown-value";

    /**
     * A value was typed in quotes that its {@link studio.mevera.imperat.command.arguments.StringMode} does not allow.
     * Placeholders: {@code %input%}, and {@code %quote%}, which is the English word for the allowed quotes,
     * {@code double} or {@code single}.
     *
     * @since 4.5.0
     */
    ResponseKey WRONG_QUOTE = () -> "args.parsing.wrong-quote";

    // Flag-related exceptions
    ResponseKey UNKNOWN_FLAG = () -> "flag.unknown";
    ResponseKey MISSING_FLAG_INPUT = () -> "flag.missing-input";
    ResponseKey FLAG_OUTSIDE_SCOPE = () -> "flag.outside-scope";
    /**
     * The same flag was entered twice. Placeholder: {@code %flag%}, its name.
     *
     * @since 4.5.0
     */
    ResponseKey DUPLICATE_FLAG = () -> "flag.duplicate";

    // Validation exceptions
    ResponseKey NUMBER_OUT_OF_RANGE = () -> "args.validation.number-out-of-range";

    // Command exceptions
    ResponseKey COOLDOWN = () -> "command.cooldown";
    /**
     * A command with {@link studio.mevera.imperat.annotations.types.Confirm @Confirm} has to be entered again before it
     * runs. Placeholders: {@code %command_line%}, the line to enter, and {@code %seconds%}, how long that is possible.
     * Sent with {@link studio.mevera.imperat.context.CommandSource#warn}.
     *
     * @since 4.5.0
     */
    ResponseKey CONFIRMATION_REQUIRED = () -> "command.confirmation-required";
    /**
     * The input matches no usage of the command. Placeholder: {@code %invalid_usage%}, the line that was entered.
     * {@link #CLOSEST_USAGE} follows if there is a similar usage.
     *
     * @since 4.5.0
     */
    ResponseKey INVALID_SYNTAX = () -> "command.invalid-syntax";
    /**
     * Comes after {@link #INVALID_SYNTAX}. Placeholder: {@code %closest_usage%}, the usage that is most similar to the
     * input.
     *
     * @since 4.5.0
     */
    ResponseKey CLOSEST_USAGE = () -> "command.closest-usage";
    /**
     * The source lacks the permission for what it entered. Placeholders: {@code %usage%}, {@code %denied_by%} for the
     * command, usage or argument that needs the permission (can be empty), and {@code %extra_msg%}, which says the
     * latter in English and is empty together with it.
     *
     * @since 4.5.0
     */
    ResponseKey PERMISSION_DENIED = () -> "command.permission-denied";
    /**
     * A command failed with an exception that no handler takes. The default text is
     * {@link studio.mevera.imperat.ImperatConfig#getUnhandledExceptionMessage()}.
     *
     * @since 4.5.0
     */
    ResponseKey UNHANDLED_EXCEPTION = () -> "command.unhandled-exception";

    // Help exceptions
    ResponseKey NO_HELP = () -> "help.not-available";
    ResponseKey NO_HELP_PAGE = () -> "help.page-not-found";

    // Help lines
    /**
     * The line above the entries of the help that Imperat renders itself. Placeholder: {@code %label%}, the command with
     * its prefix. This text is always computed on the thread of the command, see {@link Response#getText}.
     *
     * @since 4.5.0
     */
    ResponseKey HELP_HEADER = () -> "help.header";
    /**
     * The line below the entries of the help that Imperat renders itself. Placeholders: {@code %count%}, the number of
     * entries, and {@code %entries%}, which is the English word {@code entry} or {@code entries}. This text is always
     * computed on the thread of the command, see {@link Response#getText}.
     *
     * @since 4.5.0
     */
    ResponseKey HELP_FOOTER = () -> "help.footer";

}
