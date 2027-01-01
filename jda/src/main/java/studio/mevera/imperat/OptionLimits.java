package studio.mevera.imperat;

import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.annotations.parameters.NumericArgumentDecorator;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.NumericRange;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.CompletableFutureArgument;
import studio.mevera.imperat.command.arguments.type.EnumArgument;
import studio.mevera.imperat.command.arguments.type.MappedArgument;
import studio.mevera.imperat.command.arguments.type.NumberArgument;
import studio.mevera.imperat.command.arguments.type.OptionalArgument;
import studio.mevera.imperat.command.arguments.validator.ConstrainedValueValidator;
import studio.mevera.imperat.providers.SuggestionProvider;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What an argument accepts, as far as Discord can help with it: the values of an enum or of {@code @Values}, and
 * the bounds of {@code @Range}. Everything in here only excludes what the command would refuse anyway, so limits
 * that Discord cannot show are left out and the command checks the value as usual. Suggestions exclude nothing: a
 * member may enter any other value.
 *
 * @param values      the only texts it accepts, as they are declared, or {@code null} if they are not known
 * @param min         the lowest number it accepts, {@link Double#NEGATIVE_INFINITY} if there is none
 * @param max         the highest number it accepts, {@link Double#POSITIVE_INFINITY} if there is none
 * @param suggestions whether there is a provider to ask for suggestions while the member fills in the option
 */
record OptionLimits(@Nullable Set<String> values, double min, double max, boolean suggestions) {

    static final OptionLimits NONE = new OptionLimits(null, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, false);

    /** @param type reads the value of the argument, which for a flag is not {@link Argument#type()} */
    static OptionLimits of(Argument<JdaCommandSource> argument, ArgumentType<JdaCommandSource, ?> type) {
        double min = NONE.min;
        double max = NONE.max;
        if (argument.isNumeric() && readsPlainNumber(type)) {
            NumericRange range = argument.asNumeric().getRange();
            double lowest = range.hasMin() ? range.getMin() : NONE.min;
            double highest = range.hasMax() ? range.getMax() : NONE.max;
            if (lowest <= highest) {
                min = lowest;
                max = highest;
            }
        }
        return new OptionLimits(
                acceptedValues(argument, type, NumericRange.of(min, max)), min, max, hasSuggestions(argument, type));
    }

    private static boolean hasSuggestions(Argument<JdaCommandSource> argument, ArgumentType<JdaCommandSource, ?> type) {
        SuggestionProvider<JdaCommandSource> declared = argument.isFlag()
                                                                ? argument.asFlagParameter().inputSuggestionResolver()
                                                                : argument.getSuggestionResolver();
        // Discord shows the bounds of a range anyway. If it offered three numbers of it, the others would look refused.
        boolean onlyFromRange = argument instanceof NumericArgumentDecorator<?> numeric && numeric.hasSuggestionsFromRange();
        return declared != null && !onlyFromRange || hasSuggestions(type);
    }

    private static boolean hasSuggestions(ArgumentType<?, ?> type) {
        if (type instanceof OptionalArgument<?, ?> optional) {
            return hasSuggestions(optional.getValueType());
        }
        if (type instanceof CompletableFutureArgument<?, ?> future) {
            return hasSuggestions(future.getValueType());
        }
        if (type instanceof MappedArgument<?, ?, ?> mapped) {
            return mapped.hasOwnSuggestions() || hasSuggestions(mapped.unmapped());
        }
        // The provider of the built-in type for int never suggests anything.
        boolean isBuiltInInt = isBuiltInNumber(type) && type.wrappedType().getRawType() == Integer.class;
        return !isBuiltInInt && type.getSuggestionProvider() != null;
    }

    /** The type that gets the entered text in the end, without what wraps or maps its value. */
    static ArgumentType<?, ?> typeThatReads(ArgumentType<?, ?> type) {
        ArgumentType<?, ?> original = type.unmapped();
        ArgumentType<?, ?> inner = original instanceof OptionalArgument<?, ?> optional ? optional.getValueType()
                                           : original instanceof CompletableFutureArgument<?, ?> future ? future.getValueType()
                                           : null;
        return inner == null ? original : typeThatReads(inner);
    }

    /** {@code @Range} checks the resulting number, which is the entered one unless the type is mapped or a custom one. */
    private static boolean readsPlainNumber(ArgumentType<?, ?> type) {
        return type instanceof OptionalArgument<?, ?> optional
                       ? readsPlainNumber(optional.getValueType())
                       : isBuiltInNumber(type);
    }

    /** A number type of the bot may read other texts, such as {@code 10k}. */
    static boolean isBuiltInNumber(ArgumentType<?, ?> type) {
        return type instanceof NumberArgument<?, ?> && type.getClass().getEnclosingClass() == NumberArgument.class;
    }

    private static @Nullable Set<String> acceptedValues(
            Argument<JdaCommandSource> argument,
            ArgumentType<JdaCommandSource, ?> type,
            NumericRange range
    ) {
        List<ConstrainedValueValidator<JdaCommandSource>> constraints = argument.getValidators().toList().stream()
                .filter(ConstrainedValueValidator.class::isInstance)
                .map(validator -> (ConstrainedValueValidator<JdaCommandSource>) validator)
                .toList();

        Stream<String> candidates;
        if (typeThatReads(type) instanceof EnumArgument<?> enumType) {
            Object[] constants = ((Class<?>) enumType.type()).getEnumConstants();
            candidates = Arrays.stream(constants).map(constant -> ((Enum<?>) constant).name());
        } else if (!constraints.isEmpty()) {
            candidates = constraints.get(0).getAllowedValues().stream();
        } else {
            return null;
        }

        Set<String> values = candidates
                .filter(value -> constraints.stream().allMatch(constraint -> constraint.allows(value)) && isWithin(range, value))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        boolean arriveUnchanged = values.stream()
                .allMatch(value -> value.equals(value.strip()) && value.equals(String.join(" ", type.tokenizeValue(argument, value))));
        return arriveUnchanged && !values.isEmpty() ? values : null;
    }

    /** @return {@code false} if the value is a number outside the range */
    private static boolean isWithin(NumericRange range, String value) {
        try {
            return range.matches(Double.parseDouble(value));
        } catch (NumberFormatException e) {
            return true;
        }
    }

    /** The limits of an option that stands for both arguments: it accepts whatever one of them accepts. */
    OptionLimits or(OptionLimits other) {
        Set<String> either = null;
        if (values != null && other.values != null) {
            either = new LinkedHashSet<>(values);
            either.addAll(other.values);
        }
        return new OptionLimits(either, Math.min(min, other.min), Math.max(max, other.max),
                suggestions || other.suggestions);
    }

    /**
     * Discord's numbers end at 2^53. If the argument takes larger ones only, or names some as its values, they have
     * to be entered as text.
     */
    OptionType typeFor(OptionType type) {
        if (type != OptionType.INTEGER && type != OptionType.NUMBER) {
            return type;
        }
        boolean fits = values != null
                               ? valuesFit(type)
                               : min <= OptionData.MAX_POSITIVE_NUMBER && max >= OptionData.MIN_NEGATIVE_NUMBER;
        return fits ? type : OptionType.STRING;
    }

    /** @return whether an INTEGER option can carry every whole number that is accepted */
    boolean fitIntoInteger() {
        return values != null
                       ? valuesFit(OptionType.INTEGER)
                       : min >= OptionData.MIN_NEGATIVE_NUMBER && max <= OptionData.MAX_POSITIVE_NUMBER;
    }

    private boolean valuesFit(OptionType type) {
        return values.stream().allMatch(value -> toNumber(value, type) != null);
    }

    /** @param maxLength an option whose choices have more text than this gets none */
    void applyTo(OptionData option, int maxLength) {
        if (values != null
                    && values.size() <= OptionData.MAX_CHOICES
                    && values.stream().mapToInt(String::length).sum() <= maxLength
                    && addChoices(option)) {
            return;
        }
        if (suggestions && option.getType().canSupportChoices()) {
            option.setAutoComplete(true);
        }
        if (option.getType() == OptionType.INTEGER) {
            double lowest = Math.ceil(min);
            double highest = Math.floor(max);
            if (lowest <= highest) {
                if (lowest > OptionData.MIN_NEGATIVE_NUMBER) {
                    option.setMinValue((long) lowest);
                }
                if (highest < OptionData.MAX_POSITIVE_NUMBER) {
                    option.setMaxValue((long) highest);
                }
            }
        } else if (option.getType() == OptionType.NUMBER) {
            if (min > OptionData.MIN_NEGATIVE_NUMBER) {
                option.setMinValue(min);
            }
            if (max < OptionData.MAX_POSITIVE_NUMBER) {
                option.setMaxValue(max);
            }
        }
    }

    /** @return whether Discord can show all the values; if not, the option stays as it is */
    private boolean addChoices(OptionData option) {
        // A command with two equal choices is refused. Whether case makes a difference there is not documented.
        long names = values.stream().map(value -> value.toLowerCase(Locale.ROOT)).distinct().count();
        boolean showable = names == values.size()
                                   && values.stream().noneMatch(value -> value.isEmpty() || value.length() > OptionData.MAX_CHOICE_NAME_LENGTH);
        if (!showable) {
            return false;
        }

        switch (option.getType()) {
            case STRING -> values.forEach(value -> option.addChoice(value, value));
            case INTEGER, NUMBER -> {
                List<Number> numbers = values.stream().map(value -> toNumber(value, option.getType())).distinct().toList();
                if (numbers.contains(null) || numbers.size() < values.size()) {
                    return false;
                }
                values.forEach(value -> {
                    if (toNumber(value, option.getType()) instanceof Long integer) {
                        option.addChoice(value, integer);
                    } else {
                        option.addChoice(value, Double.parseDouble(value));
                    }
                });
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** @return the number that the option has to carry for this value, or {@code null} if it cannot */
    static @Nullable Number toNumber(String value, OptionType type) {
        try {
            Number number = type == OptionType.INTEGER ? (Number) Long.parseLong(value) : (Number) Double.parseDouble(value);
            double size = number.doubleValue();
            return size >= OptionData.MIN_NEGATIVE_NUMBER && size <= OptionData.MAX_POSITIVE_NUMBER ? number : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * {@code @Values} compares text, but a number comes back from Discord in one spelling: {@code 1.0} for the
     * choices {@code 1} and {@code 1.00}.
     *
     * @param number the text of a number that Discord sent
     * @return the declared value that is the same number, or else the unchanged text
     */
    String asDeclared(String number) {
        if (values == null || values.contains(number)) {
            return number;
        }
        Number sent = toNumber(number, OptionType.NUMBER);
        return values.stream()
                       .filter(value -> sent != null && sent.equals(toNumber(value, OptionType.NUMBER)))
                       .findFirst()
                       .orElse(number);
    }
}
