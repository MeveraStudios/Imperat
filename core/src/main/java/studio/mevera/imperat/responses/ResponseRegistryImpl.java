package studio.mevera.imperat.responses;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class ResponseRegistryImpl implements ResponseRegistry {

    private final Map<String, Response> responses = new ConcurrentHashMap<>();

    ResponseRegistryImpl() {
        registerDefaultResponses();
    }

    private void registerDefaultResponses() {
        // Parse exceptions - simple input-based

        // InvalidBooleanException: String input
        registerResponse(
                new Response(ResponseKey.INVALID_BOOLEAN, () -> "Invalid boolean '%input%'")
                        .addPlaceholder("input")
                        .addContextPlaceholders()
        );

        // InvalidEnumException: String input, Class<? extends Enum> enumType
        registerResponse(
                new Response(ResponseKey.WRONG_QUOTE, () -> "Invalid quoting for '%input%', use %quote% quotes")
                        .addPlaceholder("input")
                        .addPlaceholder("quote")
                        .addContextPlaceholders()
        );
        registerResponse(
                new Response(ResponseKey.INVALID_ENUM, () -> "Invalid %enum_type% '%input%'")
                        .addPlaceholder("input")
                        .addPlaceholder("enum_type")
                        .addContextPlaceholders()
        );

        // InvalidNumberFormatException: String input, NumberFormatException originalError, String numberTypeDisplay, TypeWrap<? extends Number>
        // numericType
        registerResponse(
                new Response(ResponseKey.INVALID_NUMBER_FORMAT, () -> "Invalid %number_type% format '%input%'")
                        .addPlaceholder("input")
                        .addPlaceholder("number_type")
                        .addContextPlaceholders()
        );

        registerResponse(
                new Response(ResponseKey.INVALID_CHARACTER, () -> "Invalid input '%input%', expected a single character")
                        .addPlaceholder("input")
                        .addContextPlaceholders()
        );

        // InvalidMapEntryFormatException: String input, String requiredSeparator, Reason reason
        registerResponse(
                new Response(ResponseKey.INVALID_MAP_ENTRY_FORMAT, () -> "Invalid map entry '%input%'%extra_msg%")
                        .addPlaceholder("input")
                        .addPlaceholder("extra_msg")
                        .addContextPlaceholders()
        );

        // InvalidUUIDException: String input
        registerResponse(
                new Response(ResponseKey.INVALID_UUID, () -> "Invalid uuid-format '%input%'")
                        .addPlaceholder("input")
                        .addContextPlaceholders()
        );

        // ValueOutOfConstraintException: String input, Set<String> allowedValues
        registerResponse(
                new Response(ResponseKey.VALUE_OUT_OF_CONSTRAINT, () -> "Input '%input%' is not one of: [%allowed_values%]")
                        .addPlaceholder("input")
                        .addPlaceholder("allowed_values")
                        .addContextPlaceholders()
        );

        registerResponse(
                new Response(ResponseKey.INVALID_DECIMAL, () -> "Invalid decimal number: '%input%'")
                        .addPlaceholder("input")
                        .addContextPlaceholders()
        );

        registerResponse(
                new Response(ResponseKey.INVALID_INTEGER, () -> "Invalid integer: '%input%'")
                        .addPlaceholder("input")
                        .addContextPlaceholders()
        );

        registerResponse(
                new Response(ResponseKey.INVALID_LITERAL, () -> "Invalid literal argument '%input%'")
                        .addPlaceholder("input")
                        .addContextPlaceholders()
        );

        registerResponse(
                new Response(ResponseKey.INVALID_DURATION, () -> "Invalid duration format: '%input%'")
                        .addPlaceholder("input")
                        .addContextPlaceholders()
        );

        registerResponse(
                new Response(ResponseKey.INVALID_INSTANT,
                        () -> "Invalid ISO-8601 instant: '%input%' (expected e.g. 2026-04-27T05:00:00Z)")
                        .addPlaceholder("input")
                        .addContextPlaceholders()
        );

        registerResponse(
                new Response(ResponseKey.INVALID_DATE, () -> "Invalid ISO date: '%input%' (expected e.g. 2026-04-27)")
                        .addPlaceholder("input")
                        .addContextPlaceholders()
        );

        registerResponse(
                new Response(ResponseKey.INVALID_DATE_TIME,
                        () -> "Invalid ISO date-time: '%input%' (expected e.g. 2026-04-27T05:00:00)")
                        .addPlaceholder("input")
                        .addContextPlaceholders()
        );

        registerResponse(
                new Response(ResponseKey.INVALID_PATH, () -> "Invalid path: '%input%' (%reason%)")
                        .addPlaceholder("input")
                        .addPlaceholder("reason")
                        .addContextPlaceholders()
        );

        registerResponse(
                new Response(ResponseKey.INVALID_REGEX, () -> "Invalid regex: '%input%' (%reason%)")
                        .addPlaceholder("input")
                        .addPlaceholder("reason")
                        .addContextPlaceholders()
        );

        registerResponse(
                new Response(ResponseKey.INVALID_URI, () -> "Invalid URI: '%input%' (%reason%)")
                        .addPlaceholder("input")
                        .addPlaceholder("reason")
                        .addContextPlaceholders()
        );

        registerResponse(
                new Response(ResponseKey.INVALID_INPUT_NATIVE, () -> "Invalid input '%input%': %message%")
                        .addPlaceholder("input")
                        .addPlaceholder("message")
                        .addContextPlaceholders()
        );

        registerResponse(
                new Response(ResponseKey.UNKNOWN_VALUE, () -> "Unknown %value_type% '%input%'")
                        .addPlaceholder("input")
                        .addPlaceholder("value_type")
                        .addContextPlaceholders()
        );

        // Flag-related exceptions

        // UnknownFlagException: String input
        registerResponse(
                new Response(ResponseKey.UNKNOWN_FLAG, () -> "Unknown flag '%input%'")
                        .addPlaceholder("input")
                        .addContextPlaceholders()
        );

        // MissingFlagInputException: Set<String> flagsUsed, String rawFlagEntered
        registerResponse(
                new Response(ResponseKey.MISSING_FLAG_INPUT, () -> "Please enter the value for flag(s) '%flags%'")
                        .addPlaceholder("flags")
                        .addContextPlaceholders()
        );

        // FlagOutsideCommandScopeException: RootCommand<?> wrongCmd, String flagInput
        // wrongCmd has: name(), aliases(), description(), etc.
        registerResponse(
                new Response(ResponseKey.FLAG_OUTSIDE_SCOPE,
                        () -> "Flag(s) '%flag_input%' were used (in %wrong_cmd%'s scope) outside of their command's scope")
                        .addPlaceholder("flag_input")
                        .addPlaceholder("wrong_cmd")
                        .addContextPlaceholders()
        );

        // DuplicateFlagException: String flagName
        registerResponse(
                new Response(ResponseKey.DUPLICATE_FLAG,
                        () -> "Flag '%flag%' was supplied more than once. Each flag may only appear once per command.")
                        .addPlaceholder("flag")
                        .addContextPlaceholders()
                        .markAsError()
        );

        // Complex validation exceptions

        // NumberOutOfRangeException: String originalInput, NumericArgument<?> parameter, Number value, NumericRange range
        // NumericArgument has: format(), name(), description(), type(), defaultValue(), range()
        // NumericRange has: getMin(), getMax()
        registerResponse(
                new Response(ResponseKey.NUMBER_OUT_OF_RANGE, () -> "Value '%parsed_input%' entered for argument '%formatted_argument%' must be "
                                                                            + "%formatted_range%")
                        .addContextPlaceholders()
                        .addPlaceholder("parsed_input")
                        .addPlaceholder("formatted_argument")
                        .addPlaceholder("formatted_range")
                        .addPlaceholder("input")
                        .addPlaceholder("range_min")
                        .addPlaceholder("range_max")
                        .addPlaceholder("original_input")
                        .addPlaceholder("value")
                        .addPlaceholder("parameter")
                        .addPlaceholder("parameter_name")
                        .addPlaceholder("range")
        );

        // PermissionDeniedException: String label, CommandPathway<?> executingPathway, PermissionHolder permissionIssuer
        registerResponse(
                new Response(ResponseKey.PERMISSION_DENIED, () -> "You don't have permission to execute: '%usage%'%extra_msg%")
                        .addPlaceholder("usage")
                        .addPlaceholder("denied_by")
                        .addPlaceholder("extra_msg")
                        .addContextPlaceholders()
                        .markAsError()
        );

        // Command exceptions

        // InvalidSyntaxException: String invalidUsage, CommandPathway<?> closestUsage
        registerResponse(
                new Response(ResponseKey.INVALID_SYNTAX, () -> "Invalid command usage: '%invalid_usage%'")
                        .addPlaceholder("invalid_usage")
                        .addContextPlaceholders()
                        .markAsError()
        );

        registerResponse(
                new Response(ResponseKey.CLOSEST_USAGE, () -> "You probably meant '%closest_usage%'")
                        .addPlaceholder("closest_usage")
                        .addContextPlaceholders()
                        .markAsError()
        );

        // CooldownException: Duration cooldownDuration, Instant lastTimeExecuted, Duration remainingDuration
        registerResponse(
                new Response(ResponseKey.COOLDOWN, () -> "Please wait %seconds% second(s) to execute this command again!")
                        .addContextPlaceholders()
                        .addPlaceholder("seconds")
                        .addPlaceholder("remaining_duration")
                        .addPlaceholder("cooldown_duration")
                        .addPlaceholder("last_executed")
        );

        registerResponse(
                new Response(ResponseKey.CONFIRMATION_REQUIRED,
                        () -> "Are you sure? Run '%command_line%' again within %seconds% second(s) to confirm.")
                        .addContextPlaceholders()
                        .addPlaceholder("command_line")
                        .addPlaceholder("seconds")
                        .markAsWarning()
        );

        // Help exceptions

        // NoHelpException: no specific data, but we extract from context
        registerResponse(
                new Response(ResponseKey.NO_HELP, () -> "No Help available for '%command%'")
                        .addPlaceholder("command")
                        .addContextPlaceholders()
        );

        // NoHelpPageException: no specific data, page extracted from context
        registerResponse(
                new Response(ResponseKey.NO_HELP_PAGE, () -> "Page '%page%' doesn't exist!")
                        .addPlaceholder("page")
                        .addContextPlaceholders()
        );

        // Around the entries of TextHelpRenderer
        registerResponse(
                new Response(ResponseKey.HELP_HEADER, () -> "Help for %label%")
                        .addPlaceholder("label")
                        .addContextPlaceholders()
        );

        registerResponse(
                new Response(ResponseKey.HELP_FOOTER, () -> "Displayed %count% help %entries%")
                        .addPlaceholder("count")
                        .addPlaceholder("entries")
                        .addContextPlaceholders()
        );

    }

    /**
     * A response that replaces another keeps that one's placeholders: whoever throws the key
     * goes on providing them, whether or not the replacement uses them all. It is also sent in the same way.
     */
    @Override
    public void registerResponse(Response response) {
        responses.compute(response.getKey().getKey(), (key, replaced) -> {
            if (replaced != null) {
                response.inheritFrom(replaced);
            }
            return response;
        });
    }

    @Override
    public Response getResponse(ResponseKey key) {
        return responses.get(key.getKey());
    }
}
