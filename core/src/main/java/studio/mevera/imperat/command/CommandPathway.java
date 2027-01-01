package studio.mevera.imperat.command;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.Imperat;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.ArgumentBuilder;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.arguments.FlagArgumentBuilder;
import studio.mevera.imperat.command.cooldown.CooldownHandler;
import studio.mevera.imperat.command.cooldown.CooldownRecord;
import studio.mevera.imperat.command.flags.FlagExtractor;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.context.FlagData;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.permissions.PermissionHolder;
import studio.mevera.imperat.permissions.PermissionsData;
import studio.mevera.imperat.util.Preconditions;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CompletionStage;
import java.util.function.Predicate;

/**
 * Represents a usage of a command
 * that can be used in the future during an execution
 *
 * @see Command
 */
public sealed interface CommandPathway<S extends CommandSource> extends Iterable<Argument<S>>, PermissionHolder, DescriptionHolder
        permits CommandPathwayImpl {


    static <S extends CommandSource> String formatWithTypes(Command<S> command, CommandPathway<S> usage) {
        Preconditions.notNull(usage, "usage");
        StringBuilder builder = new StringBuilder(command.getName()).append(' ');

        List<Argument<S>> params = usage.getArgumentsWithFlags();
        int i = 0;
        for (Argument<S> parameter : params) {
            builder.append(parameter.format()).append(":").append(parameter.type().getClass().getSimpleName());
            if (i != params.size() - 1) {
                builder.append(' ');
            }
            i++;
        }
        return builder.toString();
    }

    static <S extends CommandSource> String format(@Nullable String label, CommandPathway<S> usage) {
        Preconditions.notNull(usage, "usage");
        StringBuilder builder = new StringBuilder(label == null ? "" : label);
        List<Argument<S>> params = usage.getArgumentsWithFlags();
        // Only insert the label-args separator when both sides exist —
        // avoids a trailing space for label-only output (no-arg
        // subcommand pathways where {@code formatted()} renders just
        // the subcommand-chain prefix).
        if (label != null && !params.isEmpty()) {
            builder.append(' ');
        }

        int i = 0;
        for (Argument<S> parameter : params) {
            builder.append(parameter.format());
            if (i != params.size() - 1) {
                builder.append(' ');
            }
            i++;
        }
        return builder.toString();
    }

    static <S extends CommandSource> String format(@Nullable Command<S> command, CommandPathway<S> usage) {
        String label = command == null ? null : command.getName();
        return format(label, usage);
    }

    static <S extends CommandSource> Builder<S> builder() {
        return new Builder<>();
    }

    static <S extends CommandSource> Builder<S> builder(@Nullable MethodElement methodElement) {
        return new Builder<>(methodElement);
    }

    @Nullable MethodElement getMethodElement();

    /**
     * The command this pathway is registered against. Set during
     * {@link Command#addPathway(CommandPathway)} so the default
     * {@link #formatted()} implementation can build a subcommand-chain
     * prefix even when the pathway has zero positional arguments. May be
     * {@code null} for legacy / programmatically-built pathways that
     * never went through {@code addPathway}.
     */
    @Nullable Command<S> getOwningCommand();

    /**
     * Retrieves the flag extractor instance for parsing command flags from input strings.
     *
     * <p>The returned {@link FlagExtractor} is capable of parsing flag aliases from compact
     * string representations (e.g., "-abc", "alphaby") and resolving them to their
     * corresponding {@link FlagData} objects based on the command's usage configuration.
     *
     * <p>The extractor uses a greedy longest-match algorithm to handle overlapping aliases
     * efficiently. For example, if both "a" and "alpha" are valid aliases for the same flag,
     * the input "alpha" will match the longer alias rather than just "a".
     *
     * <p><strong>Usage Examples:</strong>
     * <pre>{@code
     * // Given flags: alpha["a", "alfa"], beta["b"], gamma["g", "gam"]
     * FlagExtractor<MySource> extractor = command.getFlagExtractor();
     *
     * Set<FlagData<MySource>> flags1 = extractor.extract("ab");     // alpha, beta
     * Set<FlagData<MySource>> flags2 = extractor.extract("alphag"); // alpha, gamma
     * Set<FlagData<MySource>> flags3 = extractor.extract("abx");    // throws UnknownFlagException
     * }</pre>
     *
     * <p><strong>Error Handling:</strong>
     * The extractor will throw an {@link CommandException} if the input contains
     * any characters that cannot be matched to known flag aliases.
     *
     * <p><strong>Thread Safety:</strong>
     * The returned extractor instance is thread-safe for concurrent read operations
     * but should not be used across different command contexts.
     *
     * @return a non-null flag extractor configured for this command's flag definitions
     * @throws IllegalStateException if the command usage has not been properly initialized
     *                               or if no flag definitions are available
     * @see FlagArgument
     * @since 1.9.6
     */
    @NotNull FlagExtractor<S> getFlagExtractor();

    /**
     * Checks whether the raw input is a flag
     * registered by this usage
     *
     * @param input the raw input
     * @return Whether the input is a flag and is registered in the usage
     */
    boolean hasFlag(String input);

    /**
     * Fetches the flag from the input
     *
     * @param rawInput the input
     * @return the flag from the raw input, null if it cannot be a flag
     */
    @Nullable
    FlagData<S> getFlagDataFromInput(String rawInput);

    default void addFlag(Argument<S> flagParam) {
        addFlag(flagParam.asFlagParameter());
    }

    /**
     * Adds a free flag to the usage
     * @param flagArgumentData adds a free flag to the usage
     */
    void addFlag(FlagArgument<S> flagArgumentData);

    /**
     * Adds parameters to the usage
     *
     * @param params the parameters to add
     */
    void addArguments(Argument<S>... params);

    /**
     * Adds parameters to the usage
     *
     * @param params the parameters to add
     */
    void addArguments(List<Argument<S>> params);

    /**
     * @return the parameters for this usage
     * @see Argument
     */
    List<Argument<S>> getArguments();

    /**
     * Required (non-flag) positional arguments in declaration order. The
     * pathway invariant guarantees these all appear BEFORE any optional
     * arguments — middle-positioned optionals are rejected at
     * {@link #addArguments} time.
     */
    @org.jetbrains.annotations.NotNull
    List<Argument<S>> getRequiredArguments();

    /**
     * Tail (non-flag) positional optional arguments in declaration order.
     * Always appear AFTER every required argument. Empty when the usage has
     * no positional optionals.
     */
    @org.jetbrains.annotations.NotNull
    List<Argument<S>> getTailOptionalArguments();

    /**
     * The pre-defined syntax examples for this usage.
     * @return the pre-defined examples for this {@link CommandPathway}
     */
    List<String> getExamples();

    /**
     * Adds an example to the usage
     * @param example the example to add using this usage.
     */
    void addExample(String example);

    default void addExamples(List<String> examples) {
        examples.forEach(this::addExample);
    }

    /**
     * Fetches the parameter at the index
     *
     * @param index the index of the parameter
     * @return the parameter at specified index/position
     */
    @Nullable
    Argument<S> getArgumentAt(int index);

    /**
     * @return the execution for this usage
     */
    @NotNull
    CommandExecution<S> getExecution();

    /**
     * Whether this pathway is the framework-injected fallback built from
     * {@link studio.mevera.imperat.ImperatConfig#getGlobalDefaultPathway()}
     * during command construction (the "invalid usage" handler), as opposed
     * to a user-authored pathway. Fallback pathways carry a real execution
     * but must not count as executable targets for suggestion visibility.
     */
    @ApiStatus.Internal
    default boolean isSyntheticFallback() {
        return false;
    }

    /**
     * Whether this pathway can actually run user code — either through an
     * annotated method element or through a programmatic execution supplied
     * via {@link Builder#execute(CommandExecution)}. Synthetic pathways —
     * ones keeping the shared {@link CommandExecution#empty()} instance or
     * marked as the {@link #isSyntheticFallback() framework fallback} —
     * report {@code false}. Suggestion-visibility walks use this instead of
     * a method-element-only check so builder-API commands are not hidden
     * from tab completion.
     */
    default boolean isExecutable() {
        if (getMethodElement() != null) {
            return true;
        }
        return !isSyntheticFallback() && getExecution() != CommandExecution.empty();
    }

    /**
     * @param clazz the valueType of the parameter to check upon
     * @return Whether the usage has a specific valueType of parameter
     */
    boolean hasParamType(Class<?> clazz);

    /**
     * @return Gets the minimal possible number
     * of parameters that are acceptable to initiate this
     * usage of a command.
     */
    int getMinLength();

    /**
     * @return Gets the maximum possible number
     * of parameters that are acceptable to initiate this
     * usage of a command.
     */
    int getMaxLength();

    /**
     * Searches for a parameter with specific valueType
     *
     * @param parameterPredicate the parameter condition
     * @return whether this usage has atLeast on {@link Argument} with specific condition
     * or not
     */
    boolean hasArguments(Predicate<Argument<S>> parameterPredicate);

    /**
     * @param parameterPredicate the condition
     * @return the parameter to get using a condition
     */
    @Nullable
    Argument<S> getArgumentAt(Predicate<Argument<S>> parameterPredicate);

    /**
     * @return the cool down handler {@link CooldownHandler}
     */
    @NotNull
    CooldownHandler<S> getCooldownHandler();

    /**
     * Sets the cooldown handler {@link CooldownHandler}
     *
     * @param cooldownHandler the cool down handler to set
     */
    void setCooldownHandler(CooldownHandler<S> cooldownHandler);

    /**
     * @return what a source has to do before this usage runs, {@code null} if it runs at once
     * @since 4.5.0
     */
    default @Nullable Confirmation getConfirmation() {
        return null;
    }

    default boolean isDefault() {
        return getArguments().isEmpty();
    }

    /**
     * @return the coordinator for execution of the command, {@code null} if it has none of its own. Then the
     *         {@linkplain studio.mevera.imperat.ImperatConfig#getGlobalCommandCoordinator() global one} runs it.
     */
    @Nullable CommandCoordinator<S> getCoordinator();

    /**
     * Sets the command coordinator
     *
     * @param commandCoordinator the coordinator to set, or {@code null} for the global one
     */
    void setCoordinator(@Nullable CommandCoordinator<S> commandCoordinator);

    /**
     * Executes the usage's actions
     * using the supplied {@link CommandCoordinator}
     *
     * @param imperat the api
     * @param source  the command source/sender
     * @param context the context of the command
     */
    void execute(Imperat<S> imperat, S source, ExecutionContext<S> context) throws CommandException;

    /**
     * Executes the usage's actions through {@link CommandCoordinator#coordinateAsync}.
     *
     * @param imperat the api
     * @param source  the command source/sender
     * @param context the context of the command
     * @return a stage that completes when the actions have finished, including a stage that they returned
     */
    CompletionStage<Void> executeAsync(Imperat<S> imperat, S source, ExecutionContext<S> context);

    /**
     * @param arguments the arguments
     * @return whether this usage has this sequence of arguments
     */
    boolean hasArguments(List<Argument<S>> arguments);

    default int size() {
        return getArguments().size();
    }

    default String formatted() {
        // Prefer the explicit owning command (set during addPathway) so
        // subcommand-chain prefixes are reachable even when the pathway
        // has zero positional arguments. Fall back to arguments[0].getParent()
        // for programmatically-built pathways that bypassed
        // {@code Command.addPathway}.
        Command<S> owner = getOwningCommand();
        if (owner == null) {
            List<Argument<S>> arguments = getArgumentsWithFlags();
            if (!arguments.isEmpty() && !arguments.get(0).isCommand()) {
                owner = arguments.get(0).getParent();
            }
        }

        if (owner != null && owner.hasParent()) {
            List<String> prefixes = new ArrayList<>();
            Command<S> current = owner;
            while (current != null && current.hasParent()) {
                prefixes.add(0, current.getName());
                current = current.getParent();
            }

            if (!prefixes.isEmpty()) {
                return format(String.join(" ", prefixes), this);
            }
        }
        return format((String) null, this);
    }

    default Argument<S> getLastArgument() {
        return getArgumentAt(getArguments().size() - 1);
    }

    List<Argument<S>> getArgumentsWithFlags();

    class Builder<S extends CommandSource> {

        private final List<Argument<S>> parameters = new ArrayList<>();
        private final Set<FlagArgument<S>> flagArguments = new HashSet<>();
        private final List<String> examples = new ArrayList<>(3);
        private CommandExecution<S> execution = CommandExecution.empty();
        private Description description = Description.EMPTY;
        private PermissionsData permission = PermissionsData.empty();
        private @Nullable CommandCoordinator<S> commandCoordinator;
        private @Nullable MethodElement methodElement;
        private @Nullable CooldownHandler<S> cooldownHandler;
        /** The handler made by {@link #cooldown}, also if a handler of the plugin has replaced or wrapped it since. */
        private @Nullable PathwayCooldownHandler<S> ownCooldown;
        private @Nullable Confirmation confirmation;

        Builder(@Nullable MethodElement methodElement) {
            this.methodElement = methodElement;
        }

        /**
         * Sets a handler that keeps the cooldowns of the pathway itself. The
         * {@linkplain studio.mevera.imperat.ConfigBuilder#cooldownStorage storage} of the config is only
         * for the cooldown of {@link #cooldown(long, TimeUnit)}.
         *
         * @param cooldownHandler the handler, or {@code null} for no cooldown
         * @return this builder
         */
        public Builder<S> cooldownHandler(@Nullable CooldownHandler<S> cooldownHandler) {
            this.cooldownHandler = cooldownHandler;
            return this;
        }

        Builder() {
            this(null);
        }

        public Builder<S> methodElement(MethodElement methodElement) {
            this.methodElement = methodElement;
            return this;
        }


        public Builder<S> coordinator(@Nullable CommandCoordinator<S> commandCoordinator) {
            this.commandCoordinator = commandCoordinator;
            return this;
        }

        public Builder<S> examples(String... examples) {
            this.examples.addAll(Arrays.asList(examples));
            return this;
        }

        public Builder<S> examples(List<String> examples) {
            this.examples.addAll(examples);
            return this;
        }

        public Builder<S> execute(CommandExecution<S> execution) {
            this.execution = execution;
            return this;
        }

        public Builder<S> permission(PermissionsData permission) {
            this.permission = permission;
            return this;
        }

        /**
         * Sets how long a source has to wait before it may execute the pathway again. The cooldown is kept in
         * the {@linkplain studio.mevera.imperat.ConfigBuilder#cooldownStorage storage} of the config, or in
         * memory if there is none.
         *
         * @param value the length of the cooldown
         * @param unit  the unit of the length
         * @return this builder
         */
        public Builder<S> cooldown(long value, TimeUnit unit) {
            return cooldown(value, unit, null);
        }

        /**
         * Like {@link #cooldown(long, TimeUnit)}, for every source without a permission.
         *
         * @param value      the length of the cooldown
         * @param unit       the unit of the length
         * @param permission the permission to execute the pathway during the cooldown, {@code null} for none
         * @return this builder
         */
        public Builder<S> cooldown(long value, TimeUnit unit, @Nullable String permission) {
            this.ownCooldown = new PathwayCooldownHandler<>(new CooldownRecord(value, unit, permission));
            this.cooldownHandler = ownCooldown;
            return this;
        }

        /**
         * Asks a source before the pathway runs: it has to enter the same command again within the time limit, as
         * described at {@link studio.mevera.imperat.annotations.types.Confirm}.
         *
         * @param value the length of the time limit, more than zero
         * @param unit  the unit of the length
         * @return this builder
         * @since 4.5.0
         */
        public Builder<S> confirm(long value, TimeUnit unit) {
            return confirm(value, unit, null);
        }

        /**
         * Like {@link #confirm(long, TimeUnit)}, for every source without a permission.
         *
         * @param value      the length of the time limit, more than zero
         * @param unit       the unit of the length
         * @param permission the permission to run the pathway without being asked, {@code null} for none
         * @return this builder
         * @since 4.5.0
         */
        public Builder<S> confirm(long value, TimeUnit unit, @Nullable String permission) {
            return confirmation(new Confirmation(Duration.of(value, unit.toChronoUnit()), permission));
        }

        /**
         * Like {@link #confirm(long, TimeUnit, String)}.
         *
         * @param confirmation what the source has to do, {@code null} to run the pathway at once
         * @return this builder
         * @since 4.5.0
         */
        public Builder<S> confirmation(@Nullable Confirmation confirmation) {
            this.confirmation = confirmation;
            return this;
        }

        public Builder<S> description(Description description) {
            if (description != null) {
                this.description = description;
            }
            return this;
        }

        @SafeVarargs
        public final Builder<S> arguments(ArgumentBuilder<S, ?>... builders) {
            return arguments(
                    Arrays.stream(builders).map(ArgumentBuilder::build).toList()
            );
        }

        public final Builder<S> argBuilders(List<? extends ArgumentBuilder<S, ?>> builders) {
            return arguments(
                    builders.stream().map(ArgumentBuilder::build).toList()
            );
        }

        @SafeVarargs
        public final Builder<S> arguments(Argument<S>... params) {
            return arguments(List.of(params));
        }

        public Builder<S> arguments(List<Argument<S>> params) {
            for (int i = 0; i < params.size(); i++) {
                Argument<S> parameter = params.get(i);
                if (!parameter.isCommand() && !parameter.isFlag()) {
                    parameter.setPosition(i);
                }

                this.parameters.add(parameter);
            }
            return this;
        }


        public Builder<S> withFlags(Set<FlagArgument<S>> flagArguments) {
            this.flagArguments.addAll(flagArguments);
            return this;
        }

        @SafeVarargs
        public final Builder<S> withFlags(FlagArgument<S>... flagArguments) {
            this.flagArguments.addAll(List.of(flagArguments));
            return this;
        }

        @SafeVarargs
        public final Builder<S> withFlags(FlagArgumentBuilder<S, ?>... flagArgumentBuilders) {
            this.flagArguments.addAll(Arrays.stream(flagArgumentBuilders).map(FlagArgumentBuilder::build).toList());
            return this;
        }

        public CommandPathway<S> build(@NotNull Command<S> command) {
            CommandPathwayImpl<S> impl = new CommandPathwayImpl<>(methodElement, execution);

            impl.setCoordinator(commandCoordinator);
            // The pathway appends its required arguments' permissions, so it needs its own instance.
            impl.setPermissionData(permission.copy());
            impl.describe(description);
            impl.setOwningCommand(command);

            // Then set personal parameters (these are used for tree building)
            for (Argument<S> parameter : parameters) {
                // A literal that is a subcommand already stays below its parent. This pathway may belong to a command
                // further down, and taking that one as the parent would close the chain of parents to a circle.
                if (!parameter.isCommand() || parameter.getParent() == null) {
                    parameter.setParent(command);
                }
            }
            impl.addArguments(parameters);

            flagArguments.forEach(impl::addFlag);
            impl.addExamples(this.examples);
            if (cooldownHandler != null) {
                impl.setCooldownHandler(cooldownHandler);
            }
            if (ownCooldown != null) {
                ownCooldown.belongsTo(impl);
            }
            impl.setConfirmation(confirmation);
            return impl;
        }

        public @Nullable CommandCoordinator<S> getCommandCoordinator() {
            return commandCoordinator;
        }

        public CommandExecution<S> getExecution() {
            return execution;
        }

        @Nullable
        public CooldownHandler<S> getCooldownHandler() {
            return cooldownHandler;
        }

        /**
         * @return what {@link #confirmation(Confirmation)} was given, or {@code null}
         * @since 4.5.0
         */
        public @Nullable Confirmation getConfirmation() {
            return confirmation;
        }

        public Description getDescription() {
            return description;
        }

        public List<Argument<S>> getParameters() {
            return parameters;
        }

        public List<String> getExamples() {
            return examples;
        }

        public PermissionsData getPermission() {
            return permission;
        }

        public Set<FlagArgument<S>> getFlagArguments() {
            return flagArguments;
        }

        public @Nullable MethodElement getMethodElement() {
            return methodElement;
        }

    }

}
