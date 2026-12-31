package studio.mevera.imperat.command;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.UnknownNullability;
import org.jetbrains.annotations.UnmodifiableView;
import studio.mevera.imperat.Imperat;
import studio.mevera.imperat.annotations.base.element.ParseElement;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.arguments.validator.ArgValidator;
import studio.mevera.imperat.command.processors.CommandPostProcessor;
import studio.mevera.imperat.command.processors.CommandPreProcessor;
import studio.mevera.imperat.command.suggestions.AutoCompleter;
import studio.mevera.imperat.command.tree.CommandTree;
import studio.mevera.imperat.command.tree.CommandTreeMatch;
import studio.mevera.imperat.command.tree.CommandTreeVisualizer;
import studio.mevera.imperat.command.tree.SuperCommandTree;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.context.ParsedArgument;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.exception.CommandExceptionHandler;
import studio.mevera.imperat.exception.ProcessorException;
import studio.mevera.imperat.permissions.PermissionsData;
import studio.mevera.imperat.providers.SuggestionProvider;
import studio.mevera.imperat.util.ImperatDebugger;
import studio.mevera.imperat.util.priority.PriorityList;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@ApiStatus.Internal
final class CommandImpl<S extends CommandSource> implements Command<S> {

    private final Imperat<S> imperat;

    private final String name;
    private final int position;
    private final List<String> aliases = new ArrayList<>();
    private final Map<String, Command<S>> children = new LinkedHashMap<>();
    private final AutoCompleter<S> autoCompleter;
    private final @NotNull CommandTree<S> tree;
    private final @NotNull CommandTreeVisualizer<S> visualizer;
    private final Map<Class<? extends Throwable>, CommandExceptionHandler<?, S>> errorHandlers = new HashMap<>();
    private final @NotNull SuggestionProvider<S> suggestionProvider;
    private PermissionsData permissions = PermissionsData.empty();
    private Description description = Description.EMPTY;
    private boolean suppressACPermissionChecks = false;
    private boolean secret = false;

    //pathways that are directly linked to this command, meaning that they don't include any sub-command in their allPathways
    private final CommandPathwaySet<S> dedicatedPathways = new CommandPathwaySet<>();
    private CommandPathway<S> defaultPathway;

    private final Map<String, Command<S>> shortcuts = new HashMap<>();

    private ParseElement<?> annotatedElement = null;

    private @NotNull PriorityList<CommandPreProcessor<S>> preProcessors = new PriorityList<>();
    private @NotNull PriorityList<CommandPostProcessor<S>> postProcessors = new PriorityList<>();

    private @Nullable Command<S> parent;


    CommandImpl(
            Imperat<S> imperat,
            @Nullable Command<S> parent,
            int position,
            String name,
            @Nullable ParseElement<?> annotatedElement
    ) {
        this.imperat = imperat;
        this.parent = parent;
        this.position = position;
        this.name = name.toLowerCase();
        CommandPathway<S> globalFallback = imperat.config().getGlobalDefaultPathway().build(this);
        if (globalFallback instanceof CommandPathwayImpl<S> fallbackImpl) {
            fallbackImpl.setSyntheticFallback(true);
        }
        this.setDefaultPathwayWithValidation(globalFallback);
        this.autoCompleter = imperat.config().getAutoCompleterFactory().create(this);
        this.suggestionProvider = SuggestionProvider.forCommand(this);
        this.annotatedElement = annotatedElement;
        this.tree = CommandTree.create(imperat.config(), this);
        this.visualizer = CommandTreeVisualizer.of(tree);
    }


    private void setDefaultPathwayWithValidation(CommandPathway<S> pathway) {
        if (!pathway.isDefault()) {
            throw new IllegalArgumentException(
                    "The provided pathway is not a default pathway, it must be marked as default to be set as the default pathway");
        }
        //dedicatedPathways.put(pathway);
        this.defaultPathway = pathway;
    }

    @Override
    public Collection<? extends CommandPathway<S>> getDedicatedPathways() {
        return dedicatedPathways.asSortedSet();
    }

    @Override
    public @NotNull Imperat<S> imperat() {
        return imperat;
    }

    /**
     * @return the name of the command
     */
    @Override
    public String getName() {
        return name;
    }


    @Override
    public @Nullable ParseElement<?> getAnnotatedElement() {
        return annotatedElement;
    }

    /**
     * @return the aliases for this commands
     */
    @Override
    public @UnmodifiableView List<String> aliases() {
        return aliases;
    }


    /**
     * @return The description of a command
     */
    @Override
    public @NotNull Description getDescription() {
        return description;
    }

    @Override
    public void describe(Description description) {
        this.description = description;
    }

    /**
     * @return the index of this parameter
     */
    @Override
    public int getPosition() {
        return position;
    }

    /**
     * Sets the position of this command in a syntax
     * DO NOT USE THIS FOR ANY REASON unless it's necessary to do so
     *
     * @param position the position to set
     */
    @Override
    public void setPosition(int position) {
        throw new UnsupportedOperationException("You can't modify the position of a command");
    }

    @Override
    public @NotNull CommandTreeMatch<S> execute(@UnknownNullability ExecutionContext<S> context) throws CommandException {
        ArgumentInput arguments = context.arguments();
        var copy = arguments.copy();
        return tree.execute(context, copy);
    }

    @Override
    public void visualizeTree() {
        ImperatDebugger.debug("Visualizing %s's tree", this.name);
        visualizer.visualizeSimple();
    }

    /**
     * Sets a pre-processor for the command
     *
     * @param preProcessor the pre-processor for the command
     */
    @Override
    public void addPreProcessor(@NotNull CommandPreProcessor<S> preProcessor) {
        this.preProcessors.add(preProcessor);
    }

    /**
     * Executes the pre-processing instructions in {@link CommandPreProcessor}
     *
     * @param context the context
     */
    @Override
    public void preProcess(@NotNull CommandContext<S> context) throws ProcessorException {
        for (var processor : preProcessors) {
            try {
                processor.process(context);
            } catch (CommandException e) {
                throw new ProcessorException(ProcessorException.Type.PRE, this, e);
            }
        }
    }

    /**
     * Sets a post-processor for the command
     *
     * @param postProcessor the post-processor for the command
     */
    @Override
    public void addPostProcessor(@NotNull CommandPostProcessor<S> postProcessor) {
        this.postProcessors.add(postProcessor);
    }

    /**
     * Executes the post-processing instructions in {@link CommandPostProcessor}
     *
     * @param context the context
     */
    @Override
    public void postProcess(@NotNull ExecutionContext<S> context)
            throws ProcessorException {
        for (var processor : postProcessors) {
            try {
                processor.process(context);
            } catch (CommandException e) {
                throw new ProcessorException(ProcessorException.Type.POST, this, e);
            }

        }
    }

    /**
     * Casts the parameter to a flag parameter
     *
     * @return the parameter as a flag
     */
    @Override
    public FlagArgument<S> asFlagParameter() {
        throw new UnsupportedOperationException("A command cannot be treated as a flag !");
    }

    @Override
    public boolean isGreedyString() {
        return false;
    }

    /**
     * Fetches the suggestion resolver linked to this
     * command parameter.
     *
     * @return the {@link SuggestionProvider} for a resolving suggestion
     */
    @Override
    public @NotNull SuggestionProvider<S> getSuggestionResolver() {
        return suggestionProvider;
    }

    @Override
    public void setFormat(String format) {
        throw new UnsupportedOperationException("You cannot change the format of a command/literal parameter");
    }

    @Override
    public boolean similarTo(Argument<?> parameter) {
        return this.name.equalsIgnoreCase(parameter.getName());
    }


    @Override
    public CommandTree<S> tree() {
        return this.tree;
    }

    /**
     * Sets the aliases of a command
     *
     * @param aliases the aliases for te command to set
     */
    @Override
    public void addAliases(List<String> aliases) {
        for (String alias : aliases) {
            this.aliases.add(alias.toLowerCase());
        }
    }

    /**
     * @return the default usage of the command
     * without any args
     */
    @Override
    public @NotNull CommandPathway<S> getDefaultPathway() {
        return defaultPathway;
    }

    /**
     * Sets the default command usage representation.
     *
     * @param usage the default command usage instance to be set, which must not be null
     */
    @Override
    public void setDefaultPathway(@NotNull CommandPathway<S> usage) {
        this.defaultPathway = Objects.requireNonNull(usage, "Default usage cannot be null");
    }


    /**
     * Adds a usage to the command
     *
     * @param usage the usage {@link CommandPathway} of the command
     */
    @Override
    public void addPathway(CommandPathway<S> usage) {
        // Stamp the owning command on the pathway so the default
        // {@link CommandPathway#formatted()} can build a subcommand-chain
        // prefix even when the pathway has zero positional arguments
        // (e.g. {@code @Execute void run(Source s)} on a {@code @SubCommand}).
        // Without this stamp the inference falls back to
        // {@code arguments[0].getParent()} which is unreachable when the
        // argument list is empty, and the closest-usage hint loses the
        // subcommand chain.
        if (usage instanceof CommandPathwayImpl<S> impl) {
            impl.setOwningCommand(this);
        }
        tree.parseUsage(usage);
        if (usage.isDefault()) {
            this.defaultPathway = usage;
        }

        dedicatedPathways.put(usage);
    }

    /**
     * @return Returns {@link AutoCompleter}
     * that handles all auto-completes for this command
     */
    @Override
    public AutoCompleter<S> autoCompleter() {
        return autoCompleter;
    }

    /**
     * @return Whether this command is a sub command or not
     */
    @Override
    public @Nullable Command<S> getParent() {
        return parent;
    }

    /**
     * sets the parent command
     *
     * @param parent the parent to set.
     */
    @Override
    public void setParent(@NotNull Command<S> parent) {
        if (parent == this) {
            return;
        }
        this.parent = parent;
    }

    @Override
    public @NotNull PriorityList<CommandPreProcessor<S>> getPreProcessors() {
        return preProcessors;
    }

    @Override
    public @NotNull PriorityList<CommandPostProcessor<S>> getPostProcessors() {
        return postProcessors;
    }

    @Override
    public void setPreProcessingChain(PriorityList<CommandPreProcessor<S>> chain) {
        this.preProcessors = chain;
    }

    @Override
    public void setPostProcessingChain(PriorityList<CommandPostProcessor<S>> chain) {
        this.postProcessors = chain;
    }

    @Override
    public Collection<? extends Command<S>> getAllShortcuts() {
        List<Command<S>> allShortcuts = new ArrayList<>(shortcuts.values());
        for (Command<S> subCommand : this.getSubCommands()) {
            allShortcuts.addAll(subCommand.getAllShortcuts());
        }
        return allShortcuts;
    }

    @Override
    public @NotNull CommandTreeVisualizer<S> getVisualizer() {
        return visualizer;
    }



    /**
     * Injects a created-subcommand directly into the parent's command allPathways.
     *
     * @param subCommand the subcommand to inject
     */
    @Override
    public void addSubCommand(Command<S> subCommand, String attachmentNode) {
        subCommand.setParent(this);
        children.put(subCommand.getName(), subCommand);
        for (String alias : subCommand.aliases()) {
            children.put(alias, subCommand);
        }
        this.tree.parseSubCommand(subCommand, attachmentNode);
    }

    /**
     * Remembers the pathways, subcommands and shortcuts of this command and of every command below it.
     *
     * @return puts them back when run
     */
    Runnable snapshot() {
        Command<S> knownParent = parent;
        CommandPathway<S> knownDefault = defaultPathway;
        List<CommandPathway<S>> knownPathways = List.copyOf(dedicatedPathways.asSortedSet());
        Map<String, Command<S>> knownChildren = new LinkedHashMap<>(children);
        Map<String, Command<S>> knownShortcuts = new HashMap<>(shortcuts);
        Runnable knownNodes = tree instanceof SuperCommandTree<S> nodes ? nodes.snapshot() : () -> { };

        // By identity: a command is listed once per alias, and a shortcut may be named like a subcommand.
        Set<Command<S>> below = Collections.newSetFromMap(new IdentityHashMap<>());
        below.addAll(knownChildren.values());
        below.addAll(knownShortcuts.values());
        List<CommandSnapshot> belowSnapshots = below.stream().map(CommandSnapshot::of).toList();

        return () -> {
            parent = knownParent;
            defaultPathway = knownDefault;
            dedicatedPathways.asSortedSet().clear();
            dedicatedPathways.asSortedSet().addAll(knownPathways);
            children.clear();
            children.putAll(knownChildren);
            shortcuts.clear();
            shortcuts.putAll(knownShortcuts);
            knownNodes.run();
            belowSnapshots.forEach(CommandSnapshot::restore);
        };
    }

    /**
     * @param name      the name of the wanted sub-command
     * @param recursive whether to search deeply for a subcommand.
     * @return the sub-command of a specific name from
     * this instance of a command.
     */
    @Override
    public @Nullable Command<S> getSubCommand(String name, boolean recursive) {
        Command<S> sub = children.get(name);
        if (sub != null) {
            return sub;
        }

        for (String subsNames : children.keySet()) {
            Command<S> other = children.get(subsNames);
            if (other.hasName(name)) {
                return other;
            }
        }

        if (recursive) {
            for (Command<S> child : children.values()) {
                Command<S> found = child.getSubCommand(name, true);
                if (found != null) {
                    return found;
                }
            }
        }

        return null;
    }

    /**
     * @return the subcommands of this command
     */
    @Override
    public @NotNull Collection<? extends Command<S>> getSubCommands() {
        return children.values();
    }

    @Override
    public @Nullable Command<S> getShortcut(String shortcutName) {
        return shortcuts.get(shortcutName);
    }

    @Override
    public @UnmodifiableView Collection<? extends Command<S>> getShortcuts() {
        return Collections.unmodifiableMap(shortcuts).values();
    }

    @Override
    public void addShortcut(Command<S> shortcut) {
        shortcuts.put(shortcut.getName(), shortcut);
    }

    @Override
    public boolean isSecret() {
        return secret;
    }

    @Override
    public void setSecret(boolean secret) {
        this.secret = secret;
    }
    /**
     * whether to ignore permission checks on the auto-completion of command and
     * sub commands or not
     *
     * @return whether to ignore permission checks on the auto-completion of command and
     * sub commands or not
     */
    @Override
    public boolean isIgnoringACPerms() {
        return suppressACPermissionChecks;
    }

    /**
     * if true, it will ignore permission checks
     * on the auto-completion of command and sub commands
     * <p>
     * otherwise, it will perform permission checks and
     * only tab-completes the allPathways/subcommands that you have permission for
     *
     * @param suppress true if you want to ignore the permission checks on tab completion of args
     */
    @Override
    public void setIgnoreACPermissions(boolean suppress) {
        this.suppressACPermissionChecks = suppress;
    }


    @Override
    public <T extends Throwable> void setErrorHandler(Class<T> exception, CommandExceptionHandler<T, S> resolver) {
        errorHandlers.put(exception, resolver);
    }

    @Override @SuppressWarnings("unchecked")
    public @Nullable <T extends Throwable> CommandExceptionHandler<T, S> getErrorHandlerFor(Class<T> type) {

        Class<?> current = type;
        while (current != null && Throwable.class.isAssignableFrom(current)) {
            var resolver = errorHandlers.get(current);
            if (resolver != null) {
                return (CommandExceptionHandler<T, S>) resolver;
            }
            current = current.getSuperclass();
        }

        return null;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof CommandImpl<?> command)) {
            return false;
        }
        return Objects.equals(name, command.name);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name);
    }

    @Override
    public String toString() {
        return format();
    }

    @Override
    public @NotNull PriorityList<ArgValidator<S>> getValidators() {
        throw new UnsupportedOperationException("A command does not have argument validators !");
    }

    @Override
    public void addValidator(@NotNull ArgValidator<S> validator) {
        throw new UnsupportedOperationException("A command does not have argument validators !");
    }

    @Override
    public void validate(ExecutionContext<S> context, ParsedArgument<S> parsedArgument) throws CommandException {
        throw new UnsupportedOperationException("A command does not have argument validators !");
    }

    @Override
    public @NotNull PermissionsData getPermissionsData() {
        return permissions;
    }

    @Override
    public void setPermissionData(@NotNull PermissionsData permissions) {
        this.permissions = permissions;
    }
}
