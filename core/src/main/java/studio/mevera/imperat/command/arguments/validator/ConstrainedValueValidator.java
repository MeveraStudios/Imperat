package studio.mevera.imperat.command.arguments.validator;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ParsedArgument;
import studio.mevera.imperat.exception.ArgumentParseException;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.util.priority.Priority;

import java.util.Collections;
import java.util.Set;

public final class ConstrainedValueValidator<S extends CommandSource> implements ArgValidator<S> {

    private final Set<String> allowedValues;
    private final boolean caseSensitive;

    public ConstrainedValueValidator(Set<String> allowedValues, boolean caseSensitive) {
        this.allowedValues = allowedValues;
        this.caseSensitive = caseSensitive;
    }

    private static boolean contains(String input, Set<String> allowedValues, boolean caseSensitive) {
        if (caseSensitive) {
            return allowedValues.contains(input);
        }

        for (String value : allowedValues) {
            if (input.equalsIgnoreCase(value)) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return the allowed values as they were declared
     * @since 4.5.0
     */
    public @NotNull Set<String> getAllowedValues() {
        return Collections.unmodifiableSet(allowedValues);
    }

    /**
     * @param input the text of an argument as it was entered
     * @return whether it is one of the allowed values, in any case unless this validator is case-sensitive
     * @since 4.5.0
     */
    public boolean allows(@NotNull String input) {
        return contains(input, allowedValues, caseSensitive);
    }

    @Override
    public @NotNull Priority getPriority() {
        return Priority.LOW;
    }

    @Override
    public void validate(CommandContext<S> context, ParsedArgument<S> parsedArgument) throws CommandException {
        String input = parsedArgument.getArgumentRawInput();
        if (!allows(input)) {
            throw new ArgumentParseException(ResponseKey.VALUE_OUT_OF_CONSTRAINT, input)
                          .withPlaceholder("allowed_values", String.join(",", allowedValues));
        }
    }
}
