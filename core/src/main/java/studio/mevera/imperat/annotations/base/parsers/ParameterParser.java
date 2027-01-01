package studio.mevera.imperat.annotations.base.parsers;

import studio.mevera.imperat.command.arguments.InputArgument;
import studio.mevera.imperat.command.arguments.StringMode;
import studio.mevera.imperat.annotations.types.ReadAs;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.annotations.base.AnnotationHelper;
import studio.mevera.imperat.annotations.base.element.ParameterElement;
import studio.mevera.imperat.annotations.parameters.AnnotationArgumentDecorator;
import studio.mevera.imperat.annotations.parameters.NumericArgumentDecorator;
import studio.mevera.imperat.annotations.types.ArgType;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.DefaultProvider;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Format;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.Range;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.annotations.types.Validators;
import studio.mevera.imperat.annotations.types.Values;
import studio.mevera.imperat.command.Description;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.DefaultValueProvider;
import studio.mevera.imperat.command.arguments.NumericRange;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.validator.ArgValidator;
import studio.mevera.imperat.command.arguments.validator.ConstrainedValueValidator;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.permissions.PermissionsData;
import studio.mevera.imperat.providers.SuggestionProvider;
import studio.mevera.imperat.util.TypeUtility;
import studio.mevera.imperat.util.TypeWrap;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Optional;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

final class ParameterParser<S extends CommandSource> {

    private static final String VALUES_SEPARATION_CHAR = "\\|";

    private final ImperatConfig<S> config;

    ParameterParser(ImperatConfig<S> config) {
        this.config = config;
    }

    @Nullable Argument<S> parseParameter(ParameterElement param) {
        return CommandClassParser.parsePart(param, () -> parse(param));
    }

    private @Nullable Argument<S> parse(ParameterElement param) {
        if (param.isContextResolved()) {
            return null;
        }

        // Check for flag/switch conflicts
        Flag flag = param.getAnnotation(Flag.class);
        Switch switchAnn = param.getAnnotation(Switch.class);

        if (flag != null && switchAnn != null) {
            throw new IllegalStateException("Parameter cannot have both @Flag and @Switch: " + param.getName());
        }

        // Resolve argument type
        ArgumentType<S, ?> type = resolveArgumentType(param);

        // Build base argument using Argument.of() factory
        String name = param.getName();
        boolean optional = param.isOptional();
        boolean greedyAnnotation = param.getAnnotation(Greedy.class) != null;
        ReadAs readAs = param.getAnnotation(ReadAs.class);
        if (greedyAnnotation && readAs != null && readAs.value() != StringMode.GREEDY) {
            throw new IllegalStateException("@ReadAs on '" + name + "': @Greedy cannot be combined with " + readAs.value());
        }
        boolean greedy = greedyAnnotation || readAs != null && readAs.value() == StringMode.GREEDY;

        // Collect validators
        List<ArgValidator<S>> validators = parseValidators(param);
        var suggestionProviderFunction = parseSuggestions(param);
        var defaultValueProvider = parseDefaultValue(param);
        var perms = parsePermissions(param);
        var desc = parseDescription(param);

        Argument<S> argument;
        if (flag != null) {
            String[] flagAliases = flag.value();

            argument = Argument.flag(name, type)
                           .suggestForInputValue(suggestionProviderFunction)
                           .aliases(aliasesOf(param, flagAliases))
                           .flagDefaultInputValue(defaultValueProvider)
                           .description(desc)
                           .permission(perms)
                           .validate(validators)
                           .build();

        } else if (switchAnn != null) {
            String[] switchAliases = switchAnn.value();
            argument = Argument.<S>flagSwitch(name)
                               .aliases(aliasesOf(param, switchAliases))
                               .description(desc)
                               .permission(perms)
                               .validate(validators)
                               .build();
        } else {
            // Create the argument
            argument = Argument.of(
                    name,
                    type,
                    perms,
                    desc,
                    optional,
                    greedy,
                    defaultValueProvider,
                    suggestionProviderFunction,
                    validators
            );
        }

        Format formatAnn = param.getAnnotation(Format.class);
        if (formatAnn != null) {
            argument.setFormat(config.replacePlaceholders(formatAnn.value()));
        }


        if (readAs != null) {
            ((InputArgument<S>) argument).readAs(readAs.value());
        }

        argument = AnnotationArgumentDecorator.decorate(
                argument, param
        );

        // Skip NumericArgumentDecorator when the argument is a flag —
        // the decorator extends InputArgument but doesn't implement
        // FlagArgument, so wrapping a numeric @Flag would break every
        // downstream `asFlagParameter()` cast site (FlagExtractor,
        // pathway flag list, parser, suggester). @Range on numeric
        // flags is unsupported as a result; a flag's value-type can
        // still parse the input, just without compile-time range
        // validation. Use a custom ArgumentType for that if needed.
        if (holdsNumber(param) && !argument.isFlag()) {
            Range rangeAnn = param.getAnnotation(Range.class);
            NumericRange numericRange = rangeAnn != null ? toNumericRange(rangeAnn) : NumericRange.empty();
            return NumericArgumentDecorator.decorate(
                    argument, numericRange
            );
        }

        return argument;
    }

    @SuppressWarnings("unchecked")
    private <T> ArgumentType<S, T> resolveArgumentType(ParameterElement param) {
        ArgType argTypeAnn = param.getAnnotation(ArgType.class);

        if (argTypeAnn != null) {
            if (param.getAnnotation(Flag.class) != null || param.getAnnotation(Switch.class) != null) {
                throw new IllegalStateException("@ArgType cannot be used on flag/switch parameters");
            }
            return (ArgumentType<S, T>) config.getInstanceFactory()
                                                .createInstance(config, argTypeAnn.value());
        }

        TypeWrap<T> typeWrap = (TypeWrap<T>) TypeWrap.of(param.getElement().getParameterizedType());
        ArgumentType<S, T> type = (ArgumentType<S, T>) config.getArgumentType(typeWrap.getType());

        if (type == null) {
            throw new IllegalArgumentException("Unknown type: " + typeWrap.getType().getTypeName());
        }

        return type;
    }

    /** Whether the parameter is a number, or a {@code java.util.Optional} of one. */
    private static boolean holdsNumber(ParameterElement param) {
        Type type = param.getElement().getParameterizedType();
        if (param.getElement().getType() == Optional.class && type instanceof ParameterizedType optional) {
            type = optional.getActualTypeArguments()[0];
        }
        return TypeUtility.isNumericType(TypeWrap.of(type));
    }

    /** Keeps an omitted bound omitted, so it is neither enforced nor reported. */
    private static NumericRange toNumericRange(Range range) {
        boolean hasMin = range.min() != -Double.MAX_VALUE;
        boolean hasMax = range.max() != Double.MAX_VALUE;
        if (hasMin && hasMax) {
            return NumericRange.of(range.min(), range.max());
        }
        if (hasMin) {
            return NumericRange.min(range.min());
        }
        return hasMax ? NumericRange.max(range.max()) : NumericRange.empty();
    }

    // ==================== Parameter Parsing Helpers ====================

    private Description parseDescription(ParameterElement param) {
        studio.mevera.imperat.annotations.types.Description descAnn =
                param.getAnnotation(studio.mevera.imperat.annotations.types.Description.class);
        if (descAnn != null) {
            return Description.of(config.replacePlaceholders(descAnn.value()));
        }
        return Description.EMPTY;
    }

    private PermissionsData parsePermissions(ParameterElement param) {
        Permission[] perms = param.getAnnotationsByType(Permission.class);
        PermissionsData data = PermissionsData.empty();
        for (Permission p : perms) {
            data.append(PermissionsData.fromText(config.replacePlaceholders(p.value())));
        }
        return data;
    }

    private @Nullable SuggestionProvider<S> parseSuggestions(ParameterElement param) {
        Suggest suggestAnn = param.getAnnotation(Suggest.class);
        if (suggestAnn != null) {
            return SuggestionProvider.staticSuggestions(
                    config.replacePlaceholders(suggestAnn.value())
            );
        }

        studio.mevera.imperat.annotations.types.SuggestionProvider providerAnn =
                param.getAnnotation(studio.mevera.imperat.annotations.types.SuggestionProvider.class);
        if (providerAnn != null) {
            try {
                return (SuggestionProvider<S>) config.getInstanceFactory()
                                                       .createInstance(config, providerAnn.value());
            } catch (Exception e) {
                throw new IllegalStateException(
                        "Failed to create suggestion provider for parameter: " + param.getName(), e);
            }
        } else if (param.isAnnotationPresent(Values.class)) {
            Values valuesAnn = param.getAnnotation(Values.class);
            assert valuesAnn != null;
            return SuggestionProvider.staticSuggestions(expandValues(valuesAnn).toArray(String[]::new));
        }

        return null;
    }

    private DefaultValueProvider parseDefaultValue(ParameterElement param) {
        if (!param.isOptional()) {
            return DefaultValueProvider.empty();
        }

        Default defaultAnn = param.getAnnotation(Default.class);
        DefaultProvider providerAnn = param.getAnnotation(DefaultProvider.class);

        try {
            return AnnotationHelper.deduceOptionalValueSupplier(
                    param, defaultAnn, providerAnn, DefaultValueProvider.empty());
        } catch (CommandException e) {
            throw new IllegalStateException(
                    "Failed to create default value provider for parameter: " + param.getName(), e);
        }
    }

    private List<ArgValidator<S>> parseValidators(ParameterElement param) {
        List<ArgValidator<S>> validators = new ArrayList<>();

        // @Validators annotation
        Validators validatorsAnn = param.getAnnotation(Validators.class);
        if (validatorsAnn != null) {
            for (Class<? extends ArgValidator<?>> validatorClass : validatorsAnn.value()) {
                ArgValidator<S> validator = (ArgValidator<S>)
                                                    config.getInstanceFactory().createInstance(config, validatorClass);
                validators.add(validator);
            }
        }

        Values valuesAnn = param.getAnnotation(Values.class);
        if (valuesAnn != null) {
            validators.add(new ConstrainedValueValidator<>(expandValues(valuesAnn), valuesAnn.caseSensitive()));
        }

        return validators;
    }

    /** The values a {@code @Values} parameter accepts, with placeholders replaced and {@code a|b} groups split. */
    private Set<String> expandValues(Values values) {
        return Arrays.stream(values.value())
                       .map(config::replacePlaceholders)
                       .flatMap(replaced -> Arrays.stream(replaced.split(VALUES_SEPARATION_CHAR)))
                       .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** The first of the {@code names} is the name of the argument, unless {@code @Named} gives it another one. */
    private static List<String> aliasesOf(ParameterElement param, String[] names) {
        return param.isAnnotationPresent(Named.class)
                       ? Arrays.stream(names).filter(name -> !name.equals(param.getName())).distinct().toList()
                       : Arrays.asList(names).subList(1, names.length);
    }
}
