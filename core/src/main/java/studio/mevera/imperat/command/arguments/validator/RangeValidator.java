package studio.mevera.imperat.command.arguments.validator;

import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ParsedArgument;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.responses.ResponseKey;

import java.util.Optional;

public final class RangeValidator<S extends CommandSource> implements ArgValidator<S> {

    @Override
    public void validate(CommandContext<S> context, ParsedArgument<S> parsedArgument) throws CommandException {
        Object value = parsedArgument.getArgumentParsedValue();
        if (value instanceof Optional<?> optional) {
            value = optional.orElse(null);
        }
        if (value == null) {
            return;
        }
        if (value instanceof Number number) {
            double doubleValue = number.doubleValue();
            var param = parsedArgument.getOriginalArgument().asNumeric();
            var range = param.getRange();

            if (range.isEmpty()) {
                return;
            }

            if (!range.matches(doubleValue)) {
                // Build range description
                final StringBuilder rangeBuilder = new StringBuilder();
                if (range.hasMin() && range.hasMax()) {
                    rangeBuilder.append("within ").append(range.getMin()).append('-').append(range.getMax());
                } else if (range.hasMin()) {
                    rangeBuilder.append("at least '").append(range.getMin()).append("'");
                } else if (range.hasMax()) {
                    rangeBuilder.append("at most '").append(range.getMax()).append("'");
                } else {
                    rangeBuilder.append("(Open range)");
                }

                String raw = parsedArgument.getArgumentRawInput();
                String parsed = String.valueOf(number);
                String formattedRange = rangeBuilder.toString();
                throw ResponseException.of(ResponseKey.NUMBER_OUT_OF_RANGE)
                              .withPlaceholder("input", raw)
                              .withPlaceholder("parsed_input", parsed)
                              .withPlaceholder("formatted_argument", param.format())
                              .withPlaceholder("formatted_range", formattedRange)
                              .withPlaceholder("original_input", raw)
                              .withPlaceholder("value", parsed)
                              .withPlaceholder("parameter", param.format())
                              .withPlaceholder("parameter_name", param.getName())
                              .withPlaceholder("range", formattedRange)
                              .withPlaceholder("range_min", String.valueOf(range.getMin()))
                              .withPlaceholder("range_max", String.valueOf(range.getMax()));
            }

        } else {
            throw new CommandException(
                    "Argument '" + parsedArgument.getArgumentName() + "' is not a number, its of type '" + parsedArgument.getOriginalArgument().type()
                                                                                                                   .type().getTypeName());
        }
    }
}
