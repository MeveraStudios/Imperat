package studio.mevera.imperat.command;

import static studio.mevera.imperat.util.Patterns.DOUBLE_FLAG;
import static studio.mevera.imperat.util.Patterns.SINGLE_FLAG;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.Imperat;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.cooldown.CooldownHandler;
import studio.mevera.imperat.command.flags.FlagExtractor;
import studio.mevera.imperat.command.returns.UnawaitedFailures;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.context.FlagData;
import studio.mevera.imperat.context.internal.FutureFailures;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.permissions.PermissionsData;
import studio.mevera.imperat.util.Patterns;

import java.util.concurrent.CompletionStage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

@ApiStatus.Internal
final class CommandPathwayImpl<S extends CommandSource> implements CommandPathway<S> {

    private final static int EXPECTED_PARAMETERS_CAPACITY = 8;

    private final List<Argument<S>> arguments = new ArrayList<>(EXPECTED_PARAMETERS_CAPACITY);

    private final @NotNull CommandExecution<S> execution;
    private final FlagExtractor<S> flagExtractor;
    private final Map<String, FlagData<S>> flagsByInput = new HashMap<>(4);
    private final List<String> examples = new ArrayList<>(2);
    private PermissionsData permissionsData = PermissionsData.empty();
    private Description description = Description.of("N/A");
    private @NotNull CooldownHandler<S> cooldownHandler;
    private @Nullable Confirmation confirmation;
    private @Nullable CommandCoordinator<S> commandCoordinator;
    private final @Nullable MethodElement methodElement;

    /**
     * The command this pathway was registered against — set by
     * {@link Command#addPathway(CommandPathway)} during registration.
     * Allows the default {@link CommandPathway#formatted() formatted()}
     * implementation to derive a subcommand-chain prefix even when the
     * pathway has zero positional arguments (e.g. a no-arg
     * {@code @Execute} on a {@code @SubCommand} class). Without this the
     * inference falls back to {@code arguments[0].getParent()} which is
     * unreachable when the argument list is empty, and the closest-usage
     * hint loses the subcommand chain.
     */
    private @Nullable Command<S> owningCommand;

    /**
     * Set when this pathway is the framework-injected global-default
     * fallback built during {@link CommandImpl} construction — see
     * {@link CommandPathway#isSyntheticFallback()}.
     */
    private boolean syntheticFallback = false;


    CommandPathwayImpl(@Nullable MethodElement methodElement, @NotNull CommandExecution<S> execution) {
        this.methodElement = methodElement;
        this.execution = execution;
        this.cooldownHandler = CooldownHandler.noop();
        this.commandCoordinator = null;
        this.flagExtractor = FlagExtractor.createNative(this);
    }

    @Override
    public @Nullable Command<S> getOwningCommand() {
        return owningCommand;
    }

    void setOwningCommand(@Nullable Command<S> command) {
        this.owningCommand = command;
    }

    @Override
    public boolean isSyntheticFallback() {
        return syntheticFallback;
    }

    void setSyntheticFallback(boolean syntheticFallback) {
        this.syntheticFallback = syntheticFallback;
    }

    @Override
    public @Nullable MethodElement getMethodElement() {
        return methodElement;
    }

    @Override
    public Description getDescription() {
        return description;
    }

    @Override
    public void describe(Description description) {
        this.description = description;
    }

    @Override
    public @NotNull FlagExtractor<S> getFlagExtractor() {
        return flagExtractor;
    }

    @Override
    public boolean hasFlag(String input) {
        return getFlagDataFromInput(input) != null;
    }

    @Override
    public @Nullable FlagData<S> getFlagDataFromInput(String rawInput) {
        if (rawInput == null || rawInput.isEmpty()) {
            return null;
        }

        String raw = rawInput;
        if (Patterns.isInputFlag(rawInput)) {
            boolean isSingle = SINGLE_FLAG.matcher(rawInput).matches();
            boolean isDouble = DOUBLE_FLAG.matcher(rawInput).matches();
            int offset = 0;
            if (isSingle) {
                offset = 1;
            } else if (isDouble) {
                offset = 2;
            }
            raw = rawInput.substring(offset);
        }

        return flagsByInput.get(raw.toLowerCase(Locale.ROOT));
    }

    @Override
    public void addFlag(FlagArgument<S> flagArgumentData) {
        flagExtractor.insertFlag(flagArgumentData);
        FlagData<S> flagData = flagArgumentData.flagData();
        flagsByInput.put(flagArgumentData.getName().toLowerCase(Locale.ROOT), flagData);
        for (String alias : flagData.aliases()) {
            flagsByInput.put(alias.toLowerCase(Locale.ROOT), flagData);
        }
    }

    @SafeVarargs
    @Override
    public final void addArguments(Argument<S>... params) {
        addArguments(Arrays.asList(params));
    }

    @Override
    public void addArguments(List<Argument<S>> params) {
        for (var param : params) {
            if (param.isFlag()) {
                addFlag(param.asFlagParameter());
            } else {
                if (param.isRequired() && hasOptionalNonFlagArgument()) {
                    throw new IllegalArgumentException(
                            "Cannot add required argument '" + param.getName()
                                    + "' after optional argument(s). Middle-positioned positional"
                                    + " optionals are not supported — convert to a flag (e.g. --"
                                    + param.getName() + " <value>) or move all optionals to the tail."
                    );
                }
                arguments.add(param);
                if (param.isRequired()) {
                    this.permissionsData.append(param.getPermissionsData());
                }
            }
        }
    }

    private boolean hasOptionalNonFlagArgument() {
        for (var arg : arguments) {
            if (!arg.isFlag() && arg.isOptional()) {
                return true;
            }
        }
        return false;
    }

    @Override
    public List<Argument<S>> getRequiredArguments() {
        List<Argument<S>> required = new ArrayList<>(arguments.size());
        for (var arg : arguments) {
            if (arg.isFlag()) {
                continue;
            }
            if (arg.isOptional()) {
                break;
            }
            required.add(arg);
        }
        return required;
    }

    @Override
    public List<Argument<S>> getTailOptionalArguments() {
        List<Argument<S>> optionals = new ArrayList<>();
        for (var arg : arguments) {
            if (!arg.isFlag() && arg.isOptional()) {
                optionals.add(arg);
            }
        }
        return optionals;
    }

    /**
     * Returns PERSONAL parameters only - for TREE BUILDING.
     * Inherited parameters are resolved at execution time, not parsed from input.
     */
    @Override
    public List<Argument<S>> getArguments() {
        return arguments;
    }

    /**
     * Returns ALL parameters including inherited - for EXECUTION.
     */
    @Override
    public List<Argument<S>> getArgumentsWithFlags() {
        var combined = new ArrayList<>(arguments);

        int start = arguments.size();
        var lastParam = arguments.isEmpty() ? null : arguments.get(arguments.size() - 1);
        if (lastParam != null && lastParam.isGreedy()) {
            start = arguments.size() - 1;
        }

        for (var flagParam : flagExtractor.getRegisteredFlags()) {
            flagParam.setPosition(start);
            combined.add(start, flagParam);
            start++;
        }
        return combined;
    }

    @Override
    public List<String> getExamples() {
        return examples;
    }

    @Override
    public void addExample(String example) {
        if (examples.contains(example)) {
            return;
        }
        examples.add(example);
    }

    @Override
    public @Nullable Argument<S> getArgumentAt(int index) {
        if (index < 0 || index >= arguments.size()) {
            return null;
        }
        return arguments.get(index);
    }

    @Override
    public @NotNull CommandExecution<S> getExecution() {
        return execution;
    }

    @Override
    public boolean hasParamType(Class<?> clazz) {
        return arguments.stream()
                       .anyMatch((param) -> param.valueType().equals(clazz));
    }

    @Override
    public int getMinLength() {
        return (int) arguments.stream()
                             .filter((param) -> !param.isFlag())
                             .filter((param) -> !param.isOptional())
                             .count();
    }

    @Override
    public int getMaxLength() {
        return arguments.size() + flagExtractor.getRegisteredFlags().size();
    }

    @Override
    public boolean hasArguments(Predicate<Argument<S>> parameterPredicate) {
        for (Argument<S> parameter : arguments) {
            if (parameterPredicate.test(parameter)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public @Nullable Argument<S> getArgumentAt(Predicate<Argument<S>> parameterPredicate) {
        for (Argument<S> parameter : arguments) {
            if (parameterPredicate.test(parameter)) {
                return parameter;
            }
        }
        return null;
    }

    @Override
    public @NotNull CooldownHandler<S> getCooldownHandler() {
        return cooldownHandler;
    }

    @Override
    public void setCooldownHandler(@NotNull CooldownHandler<S> cooldownHandler) {
        this.cooldownHandler = cooldownHandler;
    }

    @Override
    public @Nullable Confirmation getConfirmation() {
        return confirmation;
    }

    void setConfirmation(@Nullable Confirmation confirmation) {
        this.confirmation = confirmation;
    }

    @Override
    public @Nullable CommandCoordinator<S> getCoordinator() {
        return commandCoordinator;
    }

    @Override
    public void setCoordinator(@Nullable CommandCoordinator<S> commandCoordinator) {
        this.commandCoordinator = commandCoordinator;
    }

    @Override
    public void execute(Imperat<S> imperat, S source, ExecutionContext<S> context) throws CommandException {
        FutureFailures.reportFromNowOn(context);
        effectiveCoordinator(imperat).coordinate(context, this.execution);
    }

    @Override
    public CompletionStage<Void> executeAsync(Imperat<S> imperat, S source, ExecutionContext<S> context) {
        FutureFailures.reportFromNowOn(context);
        AwaitedExecution<S> awaited = new AwaitedExecution<>(this.execution);
        return effectiveCoordinator(imperat).coordinateAsync(context, awaited)
                       .whenComplete((ignored, error) -> {
                           if (error != null) {
                               // The result is this error, so it does not wait for the handler any longer.
                               UnawaitedFailures.report(context, awaited.completion());
                           }
                       })
                       .thenCompose(ignored -> awaited.completion());
    }

    private CommandCoordinator<S> effectiveCoordinator(Imperat<S> imperat) {
        return commandCoordinator != null ? commandCoordinator : imperat.config().getGlobalCommandCoordinator();
    }

    @Override
    public boolean hasArguments(List<Argument<S>> arguments) {
        if (this.arguments.size() != arguments.size()) {
            return false;
        }

        for (int i = 0; i < arguments.size(); i++) {
            Argument<S> thisParam = this.arguments.get(i);
            Argument<S> otherParam = arguments.get(i);
            if (!thisParam.similarTo(otherParam)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public @NotNull PermissionsData getPermissionsData() {
        return permissionsData;
    }

    @Override
    public void setPermissionData(@NotNull PermissionsData permission) {
        this.permissionsData = permission;
    }

    @Override
    public @NotNull Iterator<Argument<S>> iterator() {
        return arguments.iterator();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        CommandPathwayImpl<?> that = (CommandPathwayImpl<?>) o;
        if (this.arguments.size() != that.arguments.size()) {
            return false;
        }
        for (int i = 0; i < this.arguments.size(); i++) {
            var thisP = this.arguments.get(i);
            var thatP = that.arguments.get(i);
            assert thisP != null;
            if (!thisP.similarTo(thatP)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        return Objects.hash(arguments);
    }
}
