package studio.mevera.imperat.command.arguments;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.Description;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.ArrayArgument;
import studio.mevera.imperat.command.arguments.type.CollectionArgument;
import studio.mevera.imperat.command.arguments.type.CommandArgument;
import studio.mevera.imperat.command.arguments.type.CompletableFutureArgument;
import studio.mevera.imperat.command.arguments.type.MapArgument;
import studio.mevera.imperat.command.arguments.type.MappedArgument;
import studio.mevera.imperat.command.arguments.type.OptionalArgument;
import studio.mevera.imperat.command.arguments.type.PrimitiveArrayArgument;
import studio.mevera.imperat.command.arguments.validator.ArgValidator;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.context.ParsedArgument;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.permissions.PermissionsData;
import studio.mevera.imperat.providers.SuggestionProvider;
import studio.mevera.imperat.util.TypeUtility;
import studio.mevera.imperat.util.TypeWrap;
import studio.mevera.imperat.util.priority.PriorityList;

import java.util.Objects;

@ApiStatus.Internal
public abstract class InputArgument<S extends CommandSource> implements Argument<S> {

    protected final String name;
    protected final ArgumentType<S, ?> type;
    protected final boolean optional, flag, greedy;
    protected final DefaultValueProvider defaultValueProvider;
    protected final SuggestionProvider<S> suggestionProvider;
    private final PriorityList<ArgValidator<S>> validators = new PriorityList<>();
    protected Command<S> parentCommand;
    protected String format;
    protected PermissionsData permissionsData;
    protected Description description;
    protected int index;
    private @Nullable StringMode stringMode;

    protected InputArgument(
            String name,
            @NotNull ArgumentType<S, ?> type,
            @NotNull PermissionsData permissionsData,
            Description description,
            boolean optional, boolean flag, boolean greedy,
            @NotNull DefaultValueProvider defaultValueProvider,
            @Nullable SuggestionProvider<S> suggestionProvider
    ) {
        this.name = name;
        this.format = name;
        this.type = type;
        this.permissionsData = permissionsData;
        this.description = description;
        this.optional = optional;
        this.flag = flag;
        this.greedy = greedy;
        this.defaultValueProvider = defaultValueProvider;
        this.suggestionProvider = suggestionProvider;
    }


    /**
     * @return the name of the parameter
     */
    @Override
    public String getName() {
        return name;
    }

    @Override
    public String format() {
        return format;
    }

    @Override
    public final void setFormat(String format) {
        this.format = format;
    }

    @Override
    public @Nullable Command<S> getParent() {
        return parentCommand;
    }

    @Override
    public void setParent(@NotNull Command<S> parentCommand) {
        this.parentCommand = parentCommand;
    }


    /**
     * @return the index of this parameter
     */
    @Override
    public int getPosition() {
        return index;
    }

    /**
     * Sets the position of this parameter in a syntax
     * DO NOT USE THIS FOR ANY REASON unless it's necessary to do so
     *
     * @param position the position to set
     */
    @Override
    public void setPosition(int position) {
        this.index = position;
    }

    @Override
    public @NotNull ArgumentType<S, ?> type() {
        return type;
    }

    @Override
    public TypeWrap<?> wrappedType() {
        return type.wrappedType();
    }

    @Override
    public @NotNull PermissionsData getPermissionsData() {
        return permissionsData;
    }

    @Override
    public void setPermissionData(@NotNull PermissionsData permission) {
        this.permissionsData = permission;
    }

    /**
     * @return the default value if it's input is not present
     * in case of the parameter being optional
     */
    @Override
    public @NotNull DefaultValueProvider getDefaultValueSupplier() {
        return defaultValueProvider.isEmpty() ? type.getDefaultValueProvider() : defaultValueProvider;
    }

    /**
     * @return whether this is an optional argument
     */
    @Override
    public boolean isOptional() {
        return optional;
    }

    /**
     * @return checks whether this parameter is a flag
     */
    @Override
    public boolean isFlag() {
        return flag || this instanceof FlagArgument<?>;
    }

    /**
     * Casts the parameter to a flag parameter
     *
     * @return the parameter as a flag
     */
    @Override
    @SuppressWarnings("unchecked")
    public FlagArgument<S> asFlagParameter() {
        return (FlagArgument<S>) this;
    }

    /**
     * @return checks whether this parameter
     * consumes all the args input after it.
     */
    @Override
    public boolean isGreedy() {
        /*if ( (this.type.type() != String.class) && greedy) {
            throw new IllegalStateException(
                String.format("Usage parameter '%s' cannot be greedy while having value-valueType '%s'", name, valueType().getTypeName())
            );
        }*/
        ArgumentType<S, ?> inputType = this.type.unmapped();
        return greedy || (inputType instanceof CollectionArgument<?, ?, ?>)
                       || (inputType instanceof ArrayArgument<?, ?>)
                       || (inputType instanceof PrimitiveArrayArgument<?, ?>)
                       || (inputType instanceof MapArgument<?, ?, ?, ?>);
    }

    @Override
    public boolean isGreedyString() {
        return greedy && readsString(type);
    }

    /** Whether the input is a String, or was one before {@link ArgumentType#map} turned it into something else. */
    private static boolean readsString(ArgumentType<?, ?> type) {
        ArgumentType<?, ?> inputType = type.unmapped();
        if (inputType.equalsExactly(String.class)) {
            return true;
        }
        if (TypeUtility.isAcceptableGreedyWrapper(inputType.type()) && TypeUtility.hasGenericType(inputType.type(), String.class)) {
            return true;
        }
        ArgumentType<?, ?> wrapped = inputType instanceof OptionalArgument<?, ?> optional ? optional.getValueType()
                                             : inputType instanceof CompletableFutureArgument<?, ?> future ? future.getValueType()
                                             : null;
        return wrapped instanceof MappedArgument<?, ?, ?> && readsString(wrapped);
    }

    @Override
    public @Nullable StringMode stringMode() {
        return stringMode;
    }

    /**
     * Sets the mode this argument is read with.
     *
     * @throws IllegalStateException if the argument cannot be read that way
     */
    @ApiStatus.Internal
    public void readAs(@NotNull StringMode mode) {
        boolean valueFlag = isFlag() && !asFlagParameter().isSwitch();
        ArgumentType<S, ?> valueType = valueFlag ? asFlagParameter().flagData().inputType() : type;
        if (isFlag() && !valueFlag || !readsString(valueType)) {
            throw invalidMode("only a String can have a mode");
        }
        if (greedy && mode != StringMode.GREEDY) {
            throw invalidMode("a greedy argument cannot have the mode " + mode);
        }
        if (valueFlag && mode == StringMode.GREEDY) {
            throw invalidMode("the value of a flag cannot be greedy");
        }
        this.stringMode = mode;
    }

    private IllegalStateException invalidMode(String reason) {
        return new IllegalStateException("@ReadAs on '" + name + "': " + reason);
    }

    @Override
    public Command<S> asCommand() {
        if (!(this.type instanceof CommandArgument<?> asCommandType)) {
            throw new UnsupportedOperationException("Non-Command Parameter cannot be converted into a command parameter");
        }
        return parentCommand.getSubCommand(asCommandType.getName(), false);
    }


    /**
     * Fetches the suggestion resolver linked to this
     * command parameter.
     *
     * @return the {@link SuggestionProvider} for a resolving suggestion
     */
    @Override
    public @Nullable SuggestionProvider<S> getSuggestionResolver() {
        return suggestionProvider;
    }

    @Override
    public Description getDescription() {
        return description;
    }

    @Override
    public void describe(final Description description) {
        this.description = description;
    }

    @Override
    public void addValidator(@NotNull ArgValidator<S> validator) {
        validators.add(validator);
    }

    @Override
    public @NotNull PriorityList<ArgValidator<S>> getValidators() {
        return validators.asUnmodifiable();
    }

    @Override
    public void validate(ExecutionContext<S> context, ParsedArgument<S> parsedArgument) throws CommandException {
        for (ArgValidator<S> validator : validators) {
            validator.validate(context, parsedArgument);
        }
    }

    @Override
    public boolean similarTo(Argument<?> parameter) {
        return this.name.equalsIgnoreCase(parameter.getName())
                       && type.equalsExactly(parameter.wrappedType().getType());
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof InputArgument<?> that)) {
            return false;
        }
        return Objects.equals(parentCommand, that.parentCommand)
                       && Objects.equals(name, that.name)
                       && Objects.equals(type, that.type);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, type);
    }

    @Override
    public String toString() {
        return format();
    }

}
