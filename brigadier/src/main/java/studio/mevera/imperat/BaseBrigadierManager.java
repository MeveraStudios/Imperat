package studio.mevera.imperat;

import static com.mojang.brigadier.builder.LiteralArgumentBuilder.literal;

import com.mojang.brigadier.LiteralMessage;
import com.mojang.brigadier.Message;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.suggestions.AutoCompleter;
import studio.mevera.imperat.command.suggestions.CompletionArg;
import studio.mevera.imperat.command.suggestions.Suggestion;
import studio.mevera.imperat.command.tree.HandlerAccess;
import studio.mevera.imperat.command.tree.Node;
import studio.mevera.imperat.command.tree.projection.CommandTreeProjection;
import studio.mevera.imperat.command.tree.projection.ProjectedFlag;
import studio.mevera.imperat.command.tree.projection.ProjectedNode;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.util.Patterns;
import studio.mevera.imperat.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Brigadier-tree builder backed by a {@link CommandTreeProjection}. The
 * projection is built once per command at registration time; this class
 * walks it to emit the corresponding Brigadier {@link CommandNode} graph.
 *
 * <p>Behaviourally equivalent to the previous monolithic walker — the
 * projection takes over the per-scope pathway / flag resolution that was
 * previously inlined here, leaving this class to focus on Brigadier-shape
 * translation.</p>
 */
@SuppressWarnings("unchecked")
public abstract non-sealed class BaseBrigadierManager<S extends CommandSource> implements BrigadierManager<S> {

    /** Completing a text costs a pass over the line. Only a line with many flags of varying length has this many places for it. */
    private static final int MAX_TEXT_STARTS = 16;

    /** All types of Brigadier itself. Each of them reads one word, except for {@code greedyString()}. */
    private static final Set<Class<?>> BRIGADIER_TYPES = Set.of(
            BoolArgumentType.class, IntegerArgumentType.class, LongArgumentType.class,
            FloatArgumentType.class, DoubleArgumentType.class, StringArgumentType.class
    );
    private static final StringArgumentType WORD = StringArgumentType.word();
    private static final StringArgumentType STRING = StringArgumentType.string();
    private static final BoolArgumentType BOOL = BoolArgumentType.bool();

    protected final Imperat<S> dispatcher;
    private final BrigadierTypeRegistry<S> registeredTypes;

    protected BaseBrigadierManager(Imperat<S> dispatcher) {
        this(dispatcher, new BrigadierTypeRegistry<>());
    }

    /**
     * @param registeredTypes the types that come before those of {@link #getArgumentType(Argument)}, for a platform that can
     *                        send them to the clients
     * @since 4.5.0
     */
    protected BaseBrigadierManager(Imperat<S> dispatcher, BrigadierTypeRegistry<S> registeredTypes) {
        this.dispatcher = dispatcher;
        this.registeredTypes = registeredTypes;
    }

    /**
     * The registered type of an argument.
     *
     * @param type        what the factory has created
     * @param clientType  what the clients get for it
     * @param suggestions whether {@code type} suggests the values
     * @param wholeValue  whether one node with it stands for the whole value, and not for one word of it
     */
    private record RegisteredType(
            com.mojang.brigadier.arguments.ArgumentType<?> type,
            com.mojang.brigadier.arguments.ArgumentType<?> clientType,
            boolean suggestions,
            boolean wholeValue
    ) {

        RegisteredType forOneWord() {
            return new RegisteredType(type, clientType, suggestions, false);
        }
    }

    /**
     * Per-{@link #parseCommandIntoNode} memo of built nodes so the emitted
     * Brigadier graph is a DAG rather than a tree of copies. A child scope is
     * reachable from its parent anchor AND after every optional argument —
     * without sharing, each attach point would rebuild the entire child
     * subtree (plus alias clones), multiplying node count by
     * (optionals + 1) at every level of the tree packet sent to clients.
     *
     * <p>Keys are {@link ProjectedNode} instances (identity — the projection
     * is built once per registration). Sharing is safe because the duplicate
     * subtrees were structurally identical: same requirement closures, same
     * suggestion providers. Nodes of greedy arguments are not shared: they
     * have nothing below them, and what they suggest depends on the optional
     * argument beside them.</p>
     */
    private static final class BuildCache<S extends CommandSource, BS> {
        final java.util.Map<Object, java.util.List<CommandNode<BS>>> childNodes = new java.util.IdentityHashMap<>();
        final NodeLinker<S, BS> linker;
        /** Every factory is asked once per argument, because nodes with the same instance may become one. */
        final Map<Argument<S>, Optional<RegisteredType>> registeredTypes;
        /** The arguments of which no node may stand for the whole value, see {@link #registeredTypeAt}. */
        final Set<Argument<S>> readWordByWord;
        /** The arguments of the nodes that stand for a whole value. */
        final Map<com.mojang.brigadier.arguments.ArgumentType<?>, Argument<S>> wholeValues = new IdentityHashMap<>();

        BuildCache(
                NodeLinker<S, BS> linker,
                Map<Argument<S>, Optional<RegisteredType>> registeredTypes,
                Set<Argument<S>> readWordByWord
        ) {
            this.linker = linker;
            this.registeredTypes = registeredTypes;
            this.readWordByWord = readWordByWord;
        }

        /** The arguments of which a node stands for the whole value, but has another argument beside it. */
        Set<Argument<S>> wholeValuesBesideOthers() {
            Set<Argument<S>> arguments = Collections.newSetFromMap(new IdentityHashMap<>());
            linker.typesBesideOthers().forEach(type -> {
                if (wholeValues.containsKey(type)) {
                    arguments.add(wholeValues.get(type));
                }
            });
            return arguments;
        }
    }

    @Override
    public @NotNull <BS> LiteralCommandNode<BS> parseCommandIntoNode(@NotNull Command<S> command) {
        return parseCommandIntoNode(command, command.getName());
    }

    /**
     * Parses {@code command} into a node named {@code label}, for platforms that register every label of a
     * command on its own. The node shares nothing with those of other labels, since a platform may send
     * them later or not at all.
     *
     * @param command the command
     * @param label   the name, an alias or a namespaced form of either, exactly as the platform knows it
     * @return the parsed node
     * @since 4.5.0
     */
    public @NotNull <BS> LiteralCommandNode<BS> parseCommandIntoNode(@NotNull Command<S> command, @NotNull String label) {
        return createTree(command, label, true, new SingleQuestion<>(this::silentArgumentType, this::asksAnyway));
    }

    /**
     * Like {@link #parseCommandIntoNode(Command, String)}, but every argument has one node, and every node suggests its own
     * values and leads on to what follows it. Clients show no completions where more than one of these nodes may follow, and
     * maybe not behind them either. This is for platforms that send them another tree, made from this one.
     *
     * @param command the command
     * @param label   the name of the returned node
     * @return the parsed node
     * @since 4.5.0
     */
    protected final @NotNull <BS> LiteralCommandNode<BS> createDetailedTree(@NotNull Command<S> command, @NotNull String label) {
        return createTree(command, label, false, UnaryOperator.identity());
    }

    /**
     * @param overloadsLeadOnTogether see {@link NodeLinker}
     * @param finisher                see {@link FlagNodeWeaver}
     */
    final <BS> LiteralCommandNode<BS> createTree(
            Command<S> command,
            String label,
            boolean overloadsLeadOnTogether,
            UnaryOperator<List<CommandNode<BS>>> finisher
    ) {
        CommandTreeProjection<S> projection = CommandTreeProjection.of(command);
        Map<Argument<S>, Optional<RegisteredType>> registeredTypes = new IdentityHashMap<>();
        Set<Argument<S>> readWordByWord = Collections.newSetFromMap(new IdentityHashMap<>());
        BuildCache<S, BS> cache;
        LiteralCommandNode<BS> rootNode;
        do {
            // Which arguments get beside each other is only known once all overloads are linked. The words of a value may
            // then get beside another whole value, so this ends when there is nothing new. Mostly it does at once.
            cache = new BuildCache<>(
                    new NodeLinker<>(flagValueArgumentType(), overloadsLeadOnTogether), registeredTypes, readWordByWord
            );
            rootNode = this.buildRoot(command, label, projection.root(), cache);
        } while (readWordByWord.addAll(cache.wholeValuesBesideOthers()));
        return (LiteralCommandNode<BS>) new FlagNodeWeaver<>(createFlagNodes(command, cache), finisher).weave(rootNode);
    }

    private <BS> LiteralCommandNode<BS> buildRoot(
            Command<S> rootCommand,
            String label,
            ProjectedNode<S> root,
            BuildCache<S, BS> cache
    ) {
        Command<S> rootCmdLit = root.mainArgument().asCommand();
        HandlerAccess<S> handlers = HandlerAccess.of(dispatcher.config(), root.sourceNode());
        LiteralArgumentBuilder<BS> builder = (LiteralArgumentBuilder<BS>)
                                                     literal(label)
                    .requires((obj) -> {
                        var source = wrapCommandSource(obj);
                        return (rootCmdLit.isIgnoringACPerms()
                                        || dispatcher.config().getPermissionChecker().hasPermission(source, rootCmdLit))
                                       && isRootOpenTo(source, handlers);
                    });
        executor(rootCommand, builder);
        cache.linker.link(builder, createContinuations(rootCommand, root, 0, cache));
        LiteralCommandNode<BS> rootNode = builder.build();
        cache.linker.continueAfter(rootNode, List.of(new ScopePosition<>(root, 0)));
        return rootNode;
    }

    /**
     * Only players get the tree, so only they have something from hiding the whole command. Nodes that a source cannot
     * use do not exist for it, and the console would read "unknown command" in place of what the command answers.
     */
    private boolean isRootOpenTo(S source, HandlerAccess<S> handlers) {
        return source.isConsole() || isPlaceholder(source) || handlers.isOpenTo(source);
    }

    /**
     * Whether {@code source} only takes the place of a sender that is not known yet. Nothing is hidden from it for not
     * being the right kind of sender.
     *
     * @since 4.5.0
     */
    protected boolean isPlaceholder(@NotNull S source) {
        return false;
    }

    private <BS> CommandNode<BS> convertProjectedNode(
            Command<S> rootCommand,
            ProjectedNode<S> parentScope,
            int optionalIndex,
            ProjectedNode<S> projected,
            BuildCache<S, BS> cache
    ) {
        Argument<S> main = projected.mainArgument();

        // SimpleArgumentType / similar fixed-arity Imperat types declare
        // their token count via {@code getNumberOfParametersToConsume}.
        // Brigadier requires one node per consumed token for the client-side
        // tree to render the input as N segments — a single Brigadier node
        // would only consume the first whitespace-separated token and paint
        // the rest gray/red. Detect the count and chain N-1 string-typed
        // filler nodes after the head; the deepest node owns the executor
        // and continuations so children/optionals/flags only surface after
        // the user has typed all N tokens.
        RegisteredType registered = registeredTypeAt(rootCommand, main, cache);
        SortedSet<Integer> tokenCounts = nodeCountsOf(main, registered);
        if (tokenCounts.last() > 1) {
            return chainMultiTokenNode(rootCommand, parentScope, projected, registered, tokenCounts, cache);
        }

        boolean isGreedy = isGreedyArgument(main);

        ArgumentBuilder<BS, ?> childBuilder = createBrigadierBuilder(rootCommand, parentScope, projected, registered, cache);
        executor(rootCommand, childBuilder);
        if (!main.isCommand()) {
            suggestIfUsable(
                    (RequiredArgumentBuilder<BS, ?>) childBuilder,
                    isGreedy
                            ? createGreedyDelegateProvider(
                                    rootCommand,
                                    argumentsBeside(parentScope, optionalIndex, projected),
                                    greedyOptionalAt(parentScope, optionalIndex)
                            )
                            : positionalSuggestions(rootCommand, parentScope, main, registered)
            );
        }

        if (isGreedy) {
            return childBuilder.build();
        }
        cache.linker.link(childBuilder, createContinuations(rootCommand, projected, 0, cache));
        CommandNode<BS> scopeAnchor = childBuilder.build();
        cache.linker.continueAfter(scopeAnchor, List.of(new ScopePosition<>(projected, 0)));
        return scopeAnchor;
    }

    /**
     * Splits {@code argument.format()} on whitespace after stripping the
     * angle / square brackets ({@code <}, {@code >}, {@code [}, {@code ]})
     * and returns the part names if and only if the count matches
     * {@code expectedCount} exactly. {@code null} otherwise — callers fall
     * back to the auto-generated {@code _partN} naming scheme.
     *
     * <p>Lets users opt into named multi-token Brigadier segments by
     * authoring a {@code @Format} like {@code "<chunkX chunkZ>"} — the
     * client then renders the chain as {@code <chunkX> <chunkZ>} instead
     * of {@code <chunk> <chunk_part2>}.</p>
     */
    private @Nullable String[] derivePartNamesFromFormat(Argument<S> argument, int expectedCount) {
        String format = argument.format();
        if (format == null || format.isBlank()) {
            return null;
        }
        String cleaned = format
                                 .replace("<", "")
                                 .replace(">", "")
                                 .replace("[", "")
                                 .replace("]", "")
                                 .trim();
        if (!cleaned.contains(" ")) {
            return null;
        }
        String[] parts = cleaned.split("\\s+");
        if (parts.length != expectedCount) {
            return null;
        }
        for (String part : parts) {
            if (part.isBlank()) {
                return null;
            }
        }
        return parts;
    }

    /** How many nodes a value of {@code argument} can have: one for each token, unless its type reads all of them. */
    private SortedSet<Integer> nodeCountsOf(Argument<S> argument, @Nullable RegisteredType registered) {
        return registered != null && registered.wholeValue() ? new TreeSet<>(Set.of(1)) : tokenCountsOf(argument);
    }

    /**
     * The token counts one value of {@code argument} can span. Command literals, greedy
     * types, and types that cannot tell stay a single Brigadier node and consume their own
     * tokens server-side via {@link #executor}.
     */
    private SortedSet<Integer> tokenCountsOf(Argument<S> argument) {
        return argument.isCommand() || argument.isGreedy()
                       ? new TreeSet<>(Set.of(1))
                       : tokenCountsOf(argument, argument.type());
    }

    private SortedSet<Integer> tokenCountsOf(Argument<S> argument, ArgumentType<S, ?> type) {
        try {
            return type.getTokenCounts(argument, dispatcher.config());
        } catch (RuntimeException ignored) {
            // Custom types may refuse to report a count; treat them as one token.
            return new TreeSet<>(Set.of(1));
        }
    }

    /**
     * Builds the N-token chain for a fixed-arity positional argument:
     * head node carrying the proper Brigadier {@code ArgumentType} +
     * {@code tokenCount - 1} string-typed filler nodes. Each node is
     * independently {@link #executor executable} so partial-input
     * dispatch still routes through Imperat (the user gets a typed
     * parse error rather than a Brigadier syntax fail). Suggestions on
     * every node delegate to the same Imperat-side suggester so client
     * autocomplete reads the same list at every segment. Only the
     * DEEPEST node receives {@link #createContinuations} — children,
     * optionals, and flags reachable from the projected scope come
     * after all N tokens, matching how Imperat's tree consumes them.
     *
     * <p>Per-segment naming: if {@link #derivePartNamesFromFormat}
     * yields N parts the chain uses those (head → parts[0], filler[i]
     * → parts[i+1]). Otherwise head keeps {@code argument.getName()}
     * and fillers fall back to the auto-generated {@code _partN}
     * scheme.</p>
     */
    private <BS> CommandNode<BS> chainMultiTokenNode(
            Command<S> rootCommand,
            ProjectedNode<S> parentScope,
            ProjectedNode<S> projected,
            @Nullable RegisteredType registered,
            SortedSet<Integer> tokenCounts,
            BuildCache<S, BS> cache
    ) {
        Argument<S> main = projected.mainArgument();
        int tokenCount = tokenCounts.last();
        String[] partNames = derivePartNamesFromFormat(main, tokenCount);
        Visibility visibility = visibilityOfRequired(rootCommand, projected);

        String headName = partNames != null ? partNames[0] : main.getName();
        RequiredArgumentBuilder<BS, ?> head = RequiredArgumentBuilder.argument(headName, positionalType(parentScope, main, registered, cache));
        head.requires((Predicate<BS>) visibility);
        suggestIfUsable(head, positionalSuggestions(rootCommand, parentScope, main, registered));
        executor(rootCommand, head);

        List<ArgumentBuilder<BS, ?>> fillers = createStringTokenFillers(
                rootCommand, main, registered, tokenCount, visibility, partNames, cache
        );
        List<CommandNode<BS>> continuations = createContinuations(rootCommand, projected, 0, cache);
        return buildTokenChain(head, fillers, tokenCounts, continuations, new ScopePosition<>(projected, 0), cache);
    }

    /**
     * Creates the {@code tokenCount - 1} string-typed filler builders that
     * follow the head node, in head→deepest order (the list is empty for
     * single-token arguments). Used by both the positional-arg path
     * ({@link #chainMultiTokenNode}) and the optional-arg path
     * ({@link #createOptionalContinuation}) so fixed-arity Imperat types
     * render with one Brigadier node per consumed token regardless of
     * where they appear. Each filler shares the head's visibility
     * predicate + the same Imperat-side suggester so autocomplete reads
     * the same list at every segment.
     *
     * <p>The builders are deliberately NOT linked here: Brigadier's
     * {@link ArgumentBuilder#then(ArgumentBuilder)} builds its argument
     * immediately, so linking before continuations are attached would
     * freeze every filler as a childless snapshot. Linking happens
     * bottom-up in {@link #buildTokenChain} once the deepest builder is
     * fully populated.</p>
     *
     * <p>Filler naming: if {@code partNames} is non-null filler {@code i}
     * (1-indexed) uses {@code partNames[i]}. Otherwise the auto-generated
     * {@code <argName>_part<i+1>} scheme is used.</p>
     */
    private <BS> List<ArgumentBuilder<BS, ?>> createStringTokenFillers(
            Command<S> rootCommand,
            Argument<S> argument,
            @Nullable RegisteredType registered,
            int tokenCount,
            Visibility visibility,
            @Nullable String[] partNames,
            BuildCache<S, BS> cache
    ) {
        List<ArgumentBuilder<BS, ?>> fillers = new java.util.ArrayList<>(Math.max(0, tokenCount - 1));
        for (int i = 1; i < tokenCount; i++) {
            String fillerName = partNames != null
                                        ? partNames[i]
                                        : argument.getName() + "_part" + (i + 1);
            com.mojang.brigadier.arguments.ArgumentType<?> type =
                    registered != null ? typeOfNode(argument, registered, token -> false, cache) : getStringArgType(argument);
            RequiredArgumentBuilder<BS, ?> filler = RequiredArgumentBuilder.argument(fillerName, type);
            filler.requires((Predicate<BS>) visibility);
            suggestIfUsable(filler, valueSuggestions(rootCommand, argument, registered));
            executor(rootCommand, filler);
            fillers.add(filler);
        }
        return fillers;
    }

    /**
     * Builds a head + filler chain bottom-up and returns the built head
     * node. Bottom-up is required because {@code then(builder)} snapshots
     * the builder at call time — a top-down link would emit fillers whose
     * own children (deeper fillers, continuations) were added after
     * the snapshot and are therefore lost.
     *
     * @param tokenCounts   the depths at which a value may end (the head is 1)
     * @param continuations what follows a complete value
     * @param position      where a complete value leads to
     */
    private <BS> CommandNode<BS> buildTokenChain(
            ArgumentBuilder<BS, ?> head,
            List<ArgumentBuilder<BS, ?>> fillers,
            SortedSet<Integer> tokenCounts,
            List<CommandNode<BS>> continuations,
            ScopePosition<S> position,
            BuildCache<S, BS> cache
    ) {
        NodeLinker<S, BS> linker = cache.linker;
        CommandNode<BS> built = null;
        for (int depth = fillers.size() + 1; depth >= 1; depth--) {
            boolean closesValue = tokenCounts.contains(depth);
            List<CommandNode<BS>> children = new ArrayList<>(closesValue ? continuations : List.of());
            if (built != null) {
                // The next token is no overload of a continuation, even if a @Format gives them the same name.
                Set<String> taken = NodeLinker.namesOf(children);
                children.add(linker.renamed(built, NodeLinker.firstFree(built.getName(), taken::contains)));
            }
            ArgumentBuilder<BS, ?> builder = depth == 1 ? head : fillers.get(depth - 2);
            linker.link(builder, children);
            built = builder.build();
            if (closesValue) {
                linker.continueAfter(built, List.of(position));
            }
        }
        return built;
    }

    private <BS> ArgumentBuilder<BS, ?> createBrigadierBuilder(
            Command<S> rootCommand,
            ProjectedNode<S> parentScope,
            ProjectedNode<S> projected,
            @Nullable RegisteredType registered,
            BuildCache<S, BS> cache
    ) {
        Argument<S> argument = projected.mainArgument();
        ArgumentBuilder<BS, ?> builder = argument.isCommand()
                                                 ? LiteralArgumentBuilder.literal(argument.asCommand().getName())
                                                 : RequiredArgumentBuilder.argument(
                                                         argument.getName(), positionalType(parentScope, argument, registered, cache));

        builder.requires(argument.isCommand()
                                 ? onSource(nodeVisibility(rootCommand, projected))::test
                                 : (Predicate<BS>) visibilityOfRequired(rootCommand, projected));
        return builder;
    }

    /**
     * Sets the suggestions of {@code builder}, which has its requirement already. Brigadier itself asks every node for
     * suggestions, also those that the source cannot use.
     */
    private static <BS> void suggestIfUsable(RequiredArgumentBuilder<BS, ?> builder, SuggestionProvider<BS> suggestions) {
        builder.suggests(SingleQuestion.onlyFor(builder.getRequirement(), suggestions));
    }

    private Predicate<Object> onSource(Predicate<S> requirement) {
        return (obj) -> requirement.test(wrapCommandSource(obj));
    }

    /** The server asks this for every node and every player who joins, so the handlers are only collected once. */
    private Predicate<S> nodeVisibility(Command<S> rootCommand, ProjectedNode<S> projected) {
        HandlerAccess<S> handlers = HandlerAccess.of(dispatcher.config(), projected.sourceNode());
        boolean ignoresPermissions = ignoresPermissions(rootCommand, projected.mainArgument());
        return source -> isNodePermitted(rootCommand, projected, source) && isOpenTo(source, handlers, ignoresPermissions);
    }

    /** @param projected an argument. Subcommands have other rules, see {@link #isNodePermitted} */
    private Visibility visibilityOfRequired(Command<S> rootCommand, ProjectedNode<S> projected) {
        HandlerAccess<S> handlers = HandlerAccess.of(dispatcher.config(), projected.sourceNode());
        return new Visibility(
                onSource(nodeVisibility(rootCommand, projected)),
                waysTo(rootCommand, projected.mainArgument(), projected.sourceNode(), null, handlers),
                List.of()
        );
    }

    private boolean isOpenTo(S source, HandlerAccess<S> handlers, boolean ignoresPermissions) {
        var checker = dispatcher.config().getPermissionChecker();
        return handlers.isOpenTo(source, pathway -> ignoresPermissions || checker.hasPermission(source, pathway))
                       || isPlaceholder(source);
    }

    private static <S extends CommandSource> boolean ignoresPermissions(Command<S> rootCommand, Argument<S> argument) {
        return rootCommand.isIgnoringACPerms() || (argument.isCommand() && argument.asCommand().isIgnoringACPerms());
    }

    private boolean isNodePermitted(Command<S> rootCommand, ProjectedNode<S> projected, S source) {
        Argument<S> argument = projected.mainArgument();
        if (argument.isCommand() && argument.asCommand().isSecret()) {
            return false;
        }

        if (ignoresPermissions(rootCommand, argument)) {
            return true;
        }

        var checker = dispatcher.config().getPermissionChecker();
        if (!argument.isCommand()) {
            return checker.hasPermission(source, argument)
                           && hasPermittedPathway(projected.sourceNode(), null, source);
        }

        // Command literal: a grafted subcommand root keeps the subcommand's
        // synthetic default-pathway as its originalPathway, so a method-level
        // @Permission lives only on the TERMINAL pathway. Mirror the core
        // TreeSuggester's visibility walk: the literal is visible only if at
        // least one executable pathway beneath it is permitted.
        return checker.hasPermission(source, argument)
                       && hasVisibleExecutablePathway(projected.sourceNode(), source);
    }

    private boolean hasVisibleExecutablePathway(Node<S> node, S source) {
        var checker = dispatcher.config().getPermissionChecker();
        boolean hasExecutableTerminal = false;
        for (CommandPathway<S> pathway : node.getTerminalPathways()) {
            if (!pathway.isExecutable()) {
                continue;
            }
            hasExecutableTerminal = true;
            if (checker.hasPermission(source, pathway)) {
                return true;
            }
        }

        if (hasExecutableTerminal) {
            return false;
        }

        for (Node<S> child : node.getChildren()) {
            if (hasVisibleExecutablePathway(child, source)) {
                return true;
            }
        }

        return false;
    }

    /**
     * The optional argument at {@code optionalIndex} and the child nodes of {@code scope}.
     * Flags are NOT part of them — a {@link FlagNodeWeaver} adds them once all
     * of these nodes are linked.
     */
    private <BS> List<CommandNode<BS>> createContinuations(
            Command<S> rootCommand,
            ProjectedNode<S> scope,
            int optionalIndex,
            BuildCache<S, BS> cache
    ) {
        List<CommandNode<BS>> continuations = new ArrayList<>();
        if (optionalIndex < scope.optionalArguments().size()) {
            continuations.add(createOptionalContinuation(rootCommand, scope, optionalIndex, cache));
        }
        continuations.addAll(createChildContinuations(rootCommand, scope, optionalIndex, cache));
        return continuations;
    }

    /**
     * Suggestion provider for the {@code <flag>} node: delegates to the
     * Imperat tree suggester with the full input context and usually keeps only
     * flag-shaped entries ({@code -name}, {@code --name}, inline
     * {@code -name=value}). The core suggester owns used-flag filtering,
     * per-pathway scoping, and permission checks — this provider adds
     * nothing on top, so Brigadier and the core suggester can never
     * disagree about which flags are offered.
     *
     * <p>The arguments beside the flags have nodes of their own, so they are
     * left out here: a provider that is slow or fails must not hold back the
     * flags, nor be asked and reported a second time.</p>
     *
     * @param accepted which of the entries to keep
     */
    private @NotNull <BS> com.mojang.brigadier.suggestion.SuggestionProvider<BS>
    createFlagSuggestionProvider(Command<S> command, Predicate<String> accepted) {
        return (context, builder) -> {
            SuggestionContext<S> ctx = createSuggestionContext(command, context, builder, null);
            CompletionArg arg = ctx.getArgToComplete();
            var alignedBuilder = alignToResolvedStart(builder, context.getInput(), arg);
            return suggestFromTree(command, ctx, alignedBuilder, argument -> false, accepted);
        };
    }

    /**
     * Fills {@code builder} with the accepted suggestions of the Imperat tree suggester, see {@link #suggestionsOf}.
     *
     * @param included which arguments and subcommands may suggest something, besides the flags
     */
    private CompletableFuture<Suggestions> suggestFromTree(
            Command<S> command,
            SuggestionContext<S> context,
            SuggestionsBuilder builder,
            Predicate<Argument<S>> included,
            Predicate<String> accepted
    ) {
        return suggestionsOf(
                () -> command.tree().tabCompleteWithTooltips(context, included), context, "suggestFromTree"
        ).thenApply(suggestions -> {
            suggestions.stream()
                    .filter(suggestion -> accepted.test(suggestion.value()))
                    .forEach(suggestion -> suggest(builder, suggestion, null));
            return builder.build();
        });
    }

    /**
     * Adds {@code suggestion} with its own tooltip, or else with {@code defaultTooltip}. Brigadier shows a value more than
     * once if the tooltips are not equal, so every node that suggests it for the same argument has to keep its own tooltip.
     */
    private static void suggest(SuggestionsBuilder builder, Suggestion suggestion, @Nullable Message defaultTooltip) {
        builder.suggest(suggestion.value(), suggestion.hasTooltip() ? new Tooltip(suggestion.tooltip()) : defaultTooltip);
    }

    /**
     * The tooltip of a suggestion. Unlike a {@link LiteralMessage}, it is equal to another one with the same text, so that
     * Brigadier recognizes the same suggestion from two nodes.
     */
    private record Tooltip(String text) implements Message {

        @Override
        public String getString() {
            return text;
        }
    }

    /**
     * What {@code query} finds, with each value once and without entries that are {@code null} or empty. This does not
     * wait for asynchronous providers: the server may ask on its main thread, and a provider may need that thread to
     * answer. If one of them fails, the error handlers are told and there is nothing to suggest. Brigadier would drop the
     * failure and never answer the client, not even with the suggestions of other nodes.
     */
    private CompletableFuture<Collection<Suggestion>> suggestionsOf(
            Supplier<@Nullable CompletableFuture<List<Suggestion>>> query,
            SuggestionContext<S> context,
            String methodName
    ) {
        CompletableFuture<List<Suggestion>> answer;
        try {
            answer = query.get();
        } catch (Throwable failure) {
            answer = CompletableFuture.failedFuture(failure);
        }
        if (answer == null) {
            return CompletableFuture.completedFuture(List.of());
        }
        return answer.thenApply(BaseBrigadierManager::withoutEmptyOrRepeated).exceptionally(failure -> {
            dispatcher.config().handleExecutionError(failure, context, BaseBrigadierManager.class, methodName);
            return List.of();
        });
    }

    /** Like in {@link Imperat#autoCompleteWithTooltips}, a repeated value keeps the first tooltip there is for it. */
    private static Collection<Suggestion> withoutEmptyOrRepeated(@Nullable List<Suggestion> suggestions) {
        Map<String, Suggestion> byValue = new LinkedHashMap<>();
        for (Suggestion suggestion : suggestions == null ? List.<Suggestion>of() : suggestions) {
            if (suggestion != null && !suggestion.value().isEmpty()) {
                byValue.merge(suggestion.value(), suggestion, (first, second) -> first.hasTooltip() ? first : second);
            }
        }
        return byValue.values();
    }

    /**
     * Suggestion provider for the {@code <flag_value>} node — the position
     * right after a flag token. Delegates to the Imperat tree suggester
     * UNFILTERED: after a value flag the core returns that flag's value
     * completions; after a switch (which consumes no value) it returns the
     * remaining flags and positional/greedy suggestions for this position.
     */
    private @NotNull <BS> com.mojang.brigadier.suggestion.SuggestionProvider<BS>
    createFlagValueDelegateProvider(Command<S> command) {
        return (context, builder) -> {
            SuggestionContext<S> ctx = createSuggestionContext(command, context, builder, null);
            CompletionArg arg = ctx.getArgToComplete();
            var alignedBuilder = alignToResolvedStart(builder, context.getInput(), arg);
            return suggestFromTree(command, ctx, alignedBuilder, argument -> true, suggestion -> true);
        };
    }

    /**
     * Suggestion provider for a greedy positional node. Delegates UNFILTERED
     * to the Imperat tree suggester, which at a greedy position returns both
     * the greedy argument's own completions AND the scope's still-available
     * flag names (the flag names the skipped cyclic {@code <flag>} node would
     * otherwise have offered). This keeps {@code -flag} suggested before / at
     * greedy text while avoiding the greedy-sibling cycle Paper rejects.
     *
     * @param beside         the arguments whose own nodes stand beside this one, see {@link #createFlagSuggestionProvider}
     * @param greedyOptional the optional greedy text beside this one, if there is one. Its node only completes the text
     *                       as a whole, so this node suggests it where Imperat expects its next word.
     */
    private @NotNull <BS> com.mojang.brigadier.suggestion.SuggestionProvider<BS>
    createGreedyDelegateProvider(Command<S> command, Set<Argument<S>> beside, @Nullable Argument<S> greedyOptional) {
        return (context, builder) -> {
            SuggestionContext<S> ctx = createSuggestionContext(command, context, builder, null);
            CompletionArg arg = ctx.getArgToComplete();
            var alignedBuilder = alignToResolvedStart(builder, context.getInput(), arg);
            boolean optionalCompletesOtherText = greedyOptional != null && !Objects.equals(
                    arg.value(),
                    createSuggestionContext(command, context, builder, greedyOptional)
                            .getArgToComplete().value()
            );
            return suggestFromTree(
                    command,
                    ctx,
                    alignedBuilder,
                    argument -> !beside.contains(argument) || (optionalCompletesOtherText && argument == greedyOptional),
                    suggestion -> true
            );
        };
    }

    /**
     * Suggestion provider for a node that takes the rest of the line, whatever arguments and flags {@code command}
     * expects there. It is for platforms that cannot describe those to the client.
     *
     * <p>The completions are those of {@link Imperat#autoComplete}, and replace the word under the cursor. Greedy text
     * can be completed as a whole as well: those completions replace everything from the start of the text. Before the
     * first letter of a text and behind its first word, the suggestion provider of its argument is therefore asked more
     * than once, one time after the other: for the word under the cursor, and then for the whole text.</p>
     *
     * <p>Like {@link Imperat#autoComplete}, this does not wait for the completions: suggestion providers usually run on
     * another thread than the one that asks this provider.</p>
     *
     * @since 4.5.0
     */
    protected @NotNull <BS> SuggestionProvider<BS> createRestOfLineSuggestionProvider(@NotNull Command<S> command) {
        return (context, builder) -> {
            String input = context.getInput();
            int commandStart = startOfCommand(command, context);
            String line = input.substring(commandStart);
            S source = wrapCommandSource(context.getSource());

            CompletableFuture<Suggestions> completions = dispatcher.autoCompleteWithTooltips(source, line)
                    .thenApply(words -> suggestionsAt(input, input.lastIndexOf(' ') + 1, words));
            for (int start : startsOfGreedyText(command, line)) {
                completions = completions.thenCompose(found -> completeText(command, source, line, start)
                        .thenApply(texts -> Suggestions.merge(input, List.of(found, suggestionsAt(input, commandStart + start, texts)))));
            }
            return completions;
        };
    }

    private static Suggestions suggestionsAt(String input, int start, List<Suggestion> completions) {
        SuggestionsBuilder builder = new SuggestionsBuilder(input, start);
        withoutEmptyOrRepeated(completions).forEach(completion -> suggest(builder, completion, null));
        return builder.build();
    }

    /** What Imperat suggests when everything from {@code start} on is one value. An error is reported, and nothing suggested. */
    private CompletableFuture<List<Suggestion>> completeText(Command<S> command, S source, String line, int start) {
        int labelEnd = line.indexOf(' ');
        ArgumentInput arguments = ArgumentInput.parse(line.substring(labelEnd + 1, start));
        arguments.add(line.substring(start));
        SuggestionContext<S> context = dispatcher.config().getContextFactory()
                .createSuggestionContext(dispatcher, source, command, line.substring(0, labelEnd), arguments);
        return command.autoCompleter().autoCompleteWithTooltips(context).exceptionally(error -> {
            dispatcher.config().handleExecutionError(error, context, AutoCompleter.class, "autoComplete(context)");
            return List.of();
        });
    }

    /**
     * Where greedy text can start that is not the same as the word under the cursor: at an earlier word, or at the
     * cursor behind a space, where the text is empty while Imperat completes a blank word. Directly behind a finished
     * subcommand or a closing quote no text can start yet. There is more than one place if overloads have a different
     * number of values before their text, or if a value or flag has several lengths.
     *
     * <p>This looks at each token once, because a client can send a very long line.</p>
     */
    private List<Integer> startsOfGreedyText(Command<S> command, String line) {
        ActiveScope<S> scope = resolveActiveScope(command, line);
        SortedSet<Integer> tokensBeforeText = tokensBeforeGreedyText(scope.command());
        if (tokensBeforeText.isEmpty() || lastTokenIsFlagShaped(line)) {
            return List.of();
        }
        List<CommandPathway<S>> pathways = pathwaysOf(scope.command());
        List<Integer> starts = new ArrayList<>();
        // How many tokens of values, without the flags, can be before a token. Tokens inside a flag value have no entry.
        Map<Integer, Set<Integer>> valueTokensBefore = new HashMap<>(Map.of(0, Set.of(0)));
        int lastWord = line.lastIndexOf(' ') + 1;
        int start = scope.argsStart();
        int index = 0;
        for (; start < lastWord && !valueTokensBefore.isEmpty() && starts.size() < MAX_TEXT_STARTS; index++) {
            int end = StringUtils.endOfToken(line, start);
            Set<Integer> before = valueTokensBefore.remove(index);
            if (before != null) {
                String token = ArgumentInput.parse(line.substring(start, end)).getFirst();
                Set<FlagArgument<S>> flags = Patterns.isInputFlag(token) ? extractFlags(pathways, token) : Set.of();
                if (!flags.isEmpty()) {
                    for (int length : Patterns.inlineFlagValue(token) == null ? valueTokenCounts(flags) : Set.of(0)) {
                        valueTokensBefore.computeIfAbsent(index + 1 + length, next -> new HashSet<>()).addAll(before);
                    }
                } else {
                    if (!Collections.disjoint(before, tokensBeforeText)) {
                        starts.add(start);
                    }
                    for (int count : before) {
                        if (count < tokensBeforeText.last()) {
                            valueTokensBefore.computeIfAbsent(index + 1, next -> new HashSet<>()).add(count + 1);
                        }
                    }
                }
            }
            start = end;
            while (start < lastWord && Character.isWhitespace(line.charAt(start))) {
                start++;
            }
        }
        boolean cursorIsBehindASpace = start == lastWord && start == line.length();
        if (cursorIsBehindASpace && !Collections.disjoint(valueTokensBefore.getOrDefault(index, Set.of()), tokensBeforeText)) {
            starts.add(start);
        }
        return starts;
    }

    /** How many tokens the value behind {@code flags} can have. */
    private SortedSet<Integer> valueTokenCounts(Set<FlagArgument<S>> flags) {
        SortedSet<Integer> counts = new TreeSet<>();
        for (FlagArgument<S> flag : flags) {
            if (!flag.isSwitch()) {
                counts.addAll(tokenCountsOf(flag, flag.flagData().inputType()));
            }
        }
        return counts.isEmpty() ? new TreeSet<>(Set.of(0)) : counts;
    }

    /** How many tokens the values before a greedy argument of {@code command} can have, or nothing without such an argument. */
    private SortedSet<Integer> tokensBeforeGreedyText(Command<S> command) {
        SortedSet<Integer> tokensBeforeText = new TreeSet<>();
        for (CommandPathway<S> pathway : command.getDedicatedPathways()) {
            SortedSet<Integer> tokens = new TreeSet<>(Set.of(0));
            for (Argument<S> argument : pathway.getArguments()) {
                if (argument.isCommand() || argument.isFlag()) {
                    continue;
                }
                if (argument.isGreedy() || argument.type().isGreedy(argument)) {
                    tokensBeforeText.addAll(tokens);
                    break;
                }
                SortedSet<Integer> withArgument = new TreeSet<>();
                for (int count : tokenCountsOf(argument)) {
                    tokens.forEach(before -> withArgument.add(before + count));
                }
                tokens = withArgument;
            }
        }
        return tokensBeforeText;
    }

    /**
     * True when {@code scope} has a greedy positional descendant — a
     * direct child OR reachable through a nested positional chain (e.g.
     * {@code <target> <greedy>}).
     * <p>
     * Such a scope folds its flags into the
     * greedy node's suggester instead of emitting the cyclic
     * {@code <flag>} node.
     * <p>
     * Emitting the flag pair beside any node of a
     * greedy-bearing path is a shape modern Paper's client mirror cannot
     * serialize.
     * <p>
     * It silently drops ASK_SERVER for the whole scope, so
     * the server still computes suggestions but the client never shows
     * them.
     */
    private boolean scopeHasGreedyChild(ProjectedNode<S> scope) {
        for (ProjectedNode<S> child : scope.children()) {
            if (isOrHasGreedy(child)) {
                return true;
            }
        }
        return false;
    }

    private boolean isGreedyArgument(Argument<S> argument) {
        return !argument.isCommand() && (argument.isGreedy() || argument.type().isGreedy(argument));
    }

    private boolean isOrHasGreedy(ProjectedNode<S> node) {
        Argument<S> main = node.mainArgument();
        if (isGreedyArgument(main)) {
            return true;
        }
        if (main.isCommand()) {
            // A nested subcommand is its own serialization branch: a greedy
            // inside it does not share the position chain with this scope's
            // flags, so it must not fold this scope's flags away.
            return false;
        }
        for (ProjectedNode<S> child : node.children()) {
            if (isOrHasGreedy(child)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The arguments that are suggested by nodes beside that of {@code child}, where the next optional argument is the
     * one at {@code optionalIndex}. Subcommands are not among them.
     *
     * <p>The other optional arguments have no node there, but Imperat may still suggest one of them. Brigadier takes
     * a flag for the value of an optional argument, for example, and is then one argument ahead.</p>
     */
    private Set<Argument<S>> argumentsBeside(ProjectedNode<S> scope, int optionalIndex, ProjectedNode<S> child) {
        Set<Argument<S>> beside = Collections.newSetFromMap(new IdentityHashMap<>());
        scope.children().stream()
                .filter(sibling -> sibling != child && !sibling.mainArgument().isCommand())
                .forEach(sibling -> beside.add(sibling.mainArgument()));
        if (optionalIndex < scope.optionalArguments().size()) {
            beside.add(scope.optionalArguments().get(optionalIndex));
        }
        return beside;
    }

    /** The optional argument at {@code position}, if its node takes everything that follows, flags included. */
    private @Nullable Argument<S> textAt(ScopePosition<S> position) {
        Argument<S> optional = greedyOptionalAt(position.scope(), position.nextOptional());
        return optional != null && takesRestOfLine(getArgumentType(optional)) ? optional : null;
    }

    private @Nullable Argument<S> greedyOptionalAt(ProjectedNode<S> scope, int optionalIndex) {
        if (optionalIndex >= scope.optionalArguments().size()) {
            return null;
        }
        Argument<S> optional = scope.optionalArguments().get(optionalIndex);
        return isGreedyArgument(optional) ? optional : null;
    }

    private <BS> CommandNode<BS> createOptionalContinuation(
            Command<S> rootCommand,
            ProjectedNode<S> scope,
            int optionalIndex,
            BuildCache<S, BS> cache
    ) {
        Argument<S> optional = scope.optionalArguments().get(optionalIndex);
        RegisteredType registered = registeredTypeAt(rootCommand, optional, cache);
        SortedSet<Integer> tokenCounts = nodeCountsOf(optional, registered);
        int tokenCount = tokenCounts.last();
        String[] partNames = tokenCount > 1
                                     ? derivePartNamesFromFormat(optional, tokenCount)
                                     : null;
        Visibility visibility = visibilityOfOptional(rootCommand, optional, scope);

        // Use the format-derived head name when available so multi-token
        // optionals match their declared format ([chunkX chunkZ] →
        // [chunkX]). Falls back to the argument's own name for the
        // single-token case + the auto-generated {@code _partN} scheme
        // when the format doesn't split evenly.
        String headName = partNames != null ? partNames[0] : optional.getName();
        RequiredArgumentBuilder<BS, ?> optionalBuilder =
                RequiredArgumentBuilder.argument(headName, positionalType(scope, optional, registered, cache));
        optionalBuilder.requires((Predicate<BS>) visibility);
        suggestIfUsable(
                optionalBuilder,
                !scopeHasGreedyChild(scope) && textAt(new ScopePosition<>(scope, optionalIndex)) != null
                        ? textAndFlagSuggestions(rootCommand, scope, optional)
                        : positionalSuggestions(rootCommand, scope, optional, registered)
        );
        executor(rootCommand, optionalBuilder);

        // Chain string-typed filler nodes for fixed-arity types whose
        // {@code getNumberOfParametersToConsume} > 1, so multi-token
        // optionals render as N segments client-side too. Continuation
        // attaches to the deepest filler so the next optional / sibling
        // arrives only after all N tokens.
        List<ArgumentBuilder<BS, ?>> fillers = createStringTokenFillers(
                rootCommand, optional, registered, tokenCount, visibility, partNames, cache
        );
        List<CommandNode<BS>> continuations = createContinuations(rootCommand, scope, optionalIndex + 1, cache);
        return buildTokenChain(
                optionalBuilder, fillers, tokenCounts, continuations, new ScopePosition<>(scope, optionalIndex + 1), cache
        );
    }

    /**
     * Each child scope's node (plus its alias clones). Built nodes are
     * memoized in {@code cache} so every attach point — the scope anchor
     * and each optional-argument depth — shares the SAME node instances
     * instead of rebuilding the subtree per attach point. Only the node of a
     * greedy argument is built for each of them, see {@link #argumentsBeside}.
     */
    private <BS> List<CommandNode<BS>> createChildContinuations(
            Command<S> rootCommand,
            ProjectedNode<S> scope,
            int optionalIndex,
            BuildCache<S, BS> cache
    ) {
        List<CommandNode<BS>> continuations = new ArrayList<>();
        for (ProjectedNode<S> child : scope.children()) {
            if (isGreedyArgument(child.mainArgument())) {
                continuations.add(convertProjectedNode(rootCommand, scope, optionalIndex, child, cache));
                continue;
            }
            java.util.List<CommandNode<BS>> built = cache.childNodes.get(child);
            if (built == null) {
                built = new java.util.ArrayList<>();
                CommandNode<BS> childBrigNode = this.convertProjectedNode(rootCommand, scope, optionalIndex, child, cache);
                built.add(childBrigNode);

                Argument<S> childArgument = child.mainArgument();
                if (childArgument.isCommand()) {
                    for (String alias : childArgument.asCommand().aliases()) {
                        built.add(cache.linker.renamed(childBrigNode, alias));
                    }
                }
                cache.childNodes.put(child, built);
            }
            continuations.addAll(built);
        }
        return continuations;
    }

    private Predicate<S> optionalVisibility(Command<S> rootCommand, Argument<S> optional, ProjectedNode<S> scope) {
        HandlerAccess<S> handlers = HandlerAccess.ofOptional(dispatcher.config(), scope.sourceNode(), optional);
        return source -> isArgumentPermitted(rootCommand, optional, scope.sourceNode(), source)
                                 && isOpenTo(source, handlers, rootCommand.isIgnoringACPerms());
    }

    private Visibility visibilityOfOptional(Command<S> rootCommand, Argument<S> optional, ProjectedNode<S> scope) {
        HandlerAccess<S> handlers = HandlerAccess.ofOptional(dispatcher.config(), scope.sourceNode(), optional);
        return new Visibility(
                onSource(optionalVisibility(rootCommand, optional, scope)),
                waysTo(rootCommand, optional, scope.sourceNode(), optional, handlers),
                List.of()
        );
    }

    /**
     * The permissions of {@code argument} together with those of each pathway that makes it visible, see
     * {@link #hasPermittedPathway}.
     */
    private List<Visibility.Way> waysTo(
            Command<S> rootCommand,
            Argument<S> argument,
            Node<S> node,
            @Nullable Argument<S> declared,
            HandlerAccess<S> handlers
    ) {
        if (rootCommand.isIgnoringACPerms()) {
            return List.of(new Visibility.Way(List.of(), handlers));
        }
        List<CommandPathway<S>> pathways = new ArrayList<>();
        addExecutablePathways(node, declared, pathways);
        if (pathways.isEmpty()) {
            pathways.add(node.getOriginalPathway());
        }
        return pathways.stream().map(pathway -> new Visibility.Way(List.of(argument, pathway), handlers)).toList();
    }

    private void addExecutablePathways(Node<S> node, @Nullable Argument<S> argument, List<CommandPathway<S>> pathways) {
        for (CommandPathway<S> pathway : node.getTerminalPathways()) {
            if (isExecutableWith(pathway, argument)) {
                pathways.add(pathway);
            }
        }
        node.getChildren().forEach(child -> addExecutablePathways(child, null, pathways));
    }

    private boolean isArgumentPermitted(
            Command<S> rootCommand,
            Argument<S> argument,
            Node<S> scope,
            S source
    ) {
        if (rootCommand.isIgnoringACPerms()) {
            return true;
        }

        return dispatcher.config().getPermissionChecker().hasPermission(source, argument)
                       && hasPermittedPathway(scope, argument, source);
    }

    /**
     * True when the source may run at least one command line that passes through {@code node}.
     * Overloads share their leading nodes, so no single pathway can decide this. With
     * {@code argument} set, only pathways that declare it count at {@code node} itself.
     */
    private boolean hasPermittedPathway(Node<S> node, @Nullable Argument<S> argument, S source) {
        if (isAnyPathwayPermitted(node, argument, source)) {
            return true;
        }
        // A node no pathway runs through is governed by the pathway that created it.
        return !hasExecutablePathway(node, argument)
                       && dispatcher.config().getPermissionChecker().hasPermission(source, node.getOriginalPathway());
    }

    private boolean isAnyPathwayPermitted(Node<S> node, @Nullable Argument<S> argument, S source) {
        var checker = dispatcher.config().getPermissionChecker();
        for (CommandPathway<S> pathway : node.getTerminalPathways()) {
            if (isExecutableWith(pathway, argument) && checker.hasPermission(source, pathway)) {
                return true;
            }
        }
        for (Node<S> child : node.getChildren()) {
            if (isAnyPathwayPermitted(child, null, source)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasExecutablePathway(Node<S> node, @Nullable Argument<S> argument) {
        return node.getTerminalPathways().stream().anyMatch(pathway -> isExecutableWith(pathway, argument))
                       || node.getChildren().stream().anyMatch(child -> hasExecutablePathway(child, null));
    }

    private boolean isExecutableWith(CommandPathway<S> pathway, @Nullable Argument<S> argument) {
        return pathway.isExecutable()
                       && (argument == null
                                   || pathway.getArguments().stream().anyMatch(a -> a.getName().equals(argument.getName())));
    }

    /**
     * Whether {@code scope} gets its own flag nodes. A greedy positional child folds the
     * scope's flags into its own (core-delegated) suggester instead: flag nodes beside a
     * greedyString node are a shape modern Paper's client mirror cannot serialize.
     *
     * <p>An optional greedy argument only takes the flags right in front of it, so the scope keeps its flag nodes
     * everywhere else. See {@link ProjectedFlagNodes#areTakenByText}.</p>
     */
    private boolean emitsFlagNodes(ProjectedNode<S> scope) {
        return !scope.flags().isEmpty() && !scopeHasGreedyChild(scope);
    }

    /** A backend may have a type of its own for a greedy argument, which does not take just any text. */
    static boolean takesRestOfLine(com.mojang.brigadier.arguments.ArgumentType<?> type) {
        return type instanceof StringArgumentType string && string.getType() == StringArgumentType.StringType.GREEDY_PHRASE;
    }

    /**
     * A backend may opt out: flags won't parse client-side then (render red), but completions
     * still flow through sibling providers that delegate to the Imperat tree, and execution
     * parses server-side.
     */
    private boolean supportsFlagNodes() {
        return flagTokenArgumentType(token -> true) != null;
    }

    /**
     * The flags of every anchor and of every optional-argument depth. Their nodes are added when all
     * other nodes are linked, so that no flag node is ever joined with another one, and the names
     * of the arguments and subcommands beside it are known.
     */
    private <BS> Map<CommandNode<BS>, FlagNodeWeaver.FlagNodes<BS>> createFlagNodes(
            Command<S> command,
            BuildCache<S, BS> cache
    ) {
        boolean hasFlagNodes = supportsFlagNodes();

        Map<CommandNode<BS>, FlagNodeWeaver.FlagNodes<BS>> flagNodes = new IdentityHashMap<>();
        cache.linker.positions().forEach((attachPoint, positions) -> {
            if (attachPoint instanceof ArgumentCommandNode<BS, ?> argument && takesRestOfLine(argument.getType())) {
                return;
            }
            List<ProjectedNode<S>> flagScopes = positions.stream()
                                                         .map(ScopePosition::scope)
                                                         .filter(scope -> hasFlagNodes && emitsFlagNodes(scope))
                                                         .distinct()
                                                         .toList();
            flagNodes.put(attachPoint, new ProjectedFlagNodes<>(command, positions, flagScopes));
        });
        return flagNodes;
    }

    /**
     * Builds the nodes for the flags of one attach point.
     *
     * <p>Flags are argument nodes, NOT literals, so that every flag suggestion is
     * server-driven and a used flag can be filtered out.</p>
     *
     * <p>Every node gets an argument type of its own. Servers look nodes up by equality, which
     * ignores redirects, so two flags whose values lead to different nodes would become one.</p>
     */
    private final class ProjectedFlagNodes<BS> implements FlagNodeWeaver.FlagNodes<BS> {

        private final Command<S> command;
        private final Set<ScopePosition<S>> positions;
        private final List<ProjectedFlag<S>> flags;
        private final Set<String> names;
        private final int mostFlags;
        /** The flags that {@code <flag>} may stand for, as far as they are known. */
        private final List<ProjectedFlag<S>> valueFlags;
        private final SortedSet<Integer> valueLengths;
        private final List<Predicate<S>> flagVisibilities;
        /** The handlers of all {@link #flags}. */
        private final HandlerAccess<S> handlers;
        /** Who gets to see the texts of {@link #positions}. */
        private final List<Predicate<S>> textVisibilities;
        private final Visibility visibility;
        private final SuggestionProvider<BS> flagSuggestions;

        /** @param flagScopes the scopes of {@code positions} whose flags get nodes */
        private ProjectedFlagNodes(Command<S> command, Set<ScopePosition<S>> positions, List<ProjectedNode<S>> flagScopes) {
            List<ProjectedNode<S>> next = flagScopes.stream().flatMap(scope -> scope.children().stream()).toList();
            this.command = command;
            this.positions = positions;
            this.flags = flagScopes.stream().flatMap(scope -> scope.flags().stream()).toList();
            this.names = flags.stream().map(this::nameOf).collect(Collectors.toUnmodifiableSet());
            this.mostFlags = names.size() + next.stream().mapToInt(child -> ownValueFlags(child).size()).max().orElse(0);
            this.valueFlags = new ArrayList<>(flags);
            next.forEach(child -> valueFlags.addAll(ownValueFlags(child)));
            this.valueLengths = valueTokenCounts(valueFlags.stream().map(ProjectedFlag::flag).collect(Collectors.toSet()));
            valueLengths.remove(0);
            // A flag that nobody knows gets one token.
            valueLengths.add(1);
            Map<ProjectedFlag<S>, HandlerAccess<S>> handlersByFlag = new LinkedHashMap<>();
            flagScopes.forEach(scope -> scope.flags().forEach(flag -> handlersByFlag.put(flag, handlersOf(flag, scope))));
            this.flagVisibilities = flags.stream().map(flag -> flagVisibility(command, flag, handlersByFlag.get(flag))).toList();
            this.handlers = HandlerAccess.ofAll(dispatcher.config(), handlersByFlag.values());
            this.textVisibilities = positions.stream()
                                            .filter(position -> textAt(position) != null)
                                            .map(position -> optionalVisibility(command, textAt(position), position.scope()))
                                            .toList();
            this.visibility = new Visibility(this::isUsable, waysToFlags(handlersByFlag), visibilityOfTexts());
            this.flagSuggestions = SingleQuestion.onlyFor((Predicate<BS>) visibility, flagSuggestions());
        }

        private List<Visibility.Way> waysToFlags(Map<ProjectedFlag<S>, HandlerAccess<S>> handlersByFlag) {
            return flags.stream().flatMap(flag -> waysTo(command, flag, handlersByFlag.get(flag)).stream()).toList();
        }

        private List<Visibility> visibilityOfTexts() {
            return positions.stream()
                           .filter(position -> textAt(position) != null)
                           .map(position -> visibilityOfOptional(command, textAt(position), position.scope()))
                           .toList();
        }

        private String nameOf(ProjectedFlag<S> flag) {
            return flag.name().toLowerCase(Locale.ROOT);
        }

        /** The parser takes the flags of a subcommand before its name too. Those with a value fit {@code <flag>}. */
        private List<ProjectedFlag<S>> ownValueFlags(ProjectedNode<S> next) {
            return next.flags().stream().filter(flag -> !flag.isSwitch() && !names.contains(nameOf(flag))).toList();
        }

        @Override
        public Set<String> names() {
            return names;
        }

        @Override
        public int mostFlags() {
            return mostFlags;
        }

        @Override
        public SortedSet<Integer> valueLengths() {
            return valueLengths;
        }

        @Override
        public CommandNode<BS> createSwitch(String name) {
            var type = flagTokenArgumentType(token -> isCompleteFlag(flags, token));
            // The <flag> node beside it suggests every flag. An argument may have the same name, and ask the server.
            var silentType = silentArgumentType(type);
            return builder(name, silentType == null ? type : silentType, null).build();
        }

        @Override
        public CommandNode<BS> createFlag(String name, int valueLength, CommandNode<BS> afterValue) {
            var type = flagTokenArgumentType(token -> !isCompleteFlag(flags, token) && takesValueOf(valueLength, token));
            RequiredArgumentBuilder<BS, ?> flag = builder(name, type, flagSuggestions);
            CommandNode<BS> value = valueBuilder(valueLength, flagValueArgumentType()).redirect(afterValue).build();
            for (int token = valueLength - 1; token >= 1; token--) {
                value = valueBuilder(token, flagValueArgumentType()).then(value).build();
            }
            return flag.then(value).build();
        }

        /**
         * What a {@code <flag>} suggests. If the value before it may have more tokens, Brigadier sees a complete value
         * and the next word here, while Imperat still completes the value.
         */
        private SuggestionProvider<BS> flagSuggestions() {
            boolean valuesVary = valueFlags.stream().anyMatch(flag -> valueTokenCounts(Set.of(flag.flag())).size() > 1);
            return createFlagSuggestionProvider(command, suggestion -> valuesVary || isFlagShaped(suggestion));
        }

        private boolean takesValueOf(int length, String token) {
            SortedSet<Integer> lengths = valueTokenCounts(resolveFlags(valueFlags, token));
            return lengths.contains(length) || (length == 1 && lengths.contains(0));
        }

        @Override
        public CommandNode<BS> createSurplusFlag(String name) {
            var type = flagTokenArgumentType(token -> true);
            RequiredArgumentBuilder<BS, ?> flag = builder(name, type, flagSuggestions);
            flag.then(valueBuilder(1, StringArgumentType.greedyString()));
            return flag.build();
        }

        /** @param token which token of the value this is, named like those of an argument with several tokens */
        private RequiredArgumentBuilder<BS, ?> valueBuilder(int token, com.mojang.brigadier.arguments.ArgumentType<?> type) {
            return builder(token == 1 ? "flag_value" : "flag_value_part" + token, type,
                    SingleQuestion.onlyFor((Predicate<BS>) visibility, createFlagValueDelegateProvider(command)));
        }

        private RequiredArgumentBuilder<BS, ?> builder(
                String name,
                com.mojang.brigadier.arguments.ArgumentType<?> type,
                @Nullable SuggestionProvider<BS> suggestions
        ) {
            RequiredArgumentBuilder<BS, ?> builder = RequiredArgumentBuilder.argument(name, type);
            builder.requires((Predicate<BS>) visibility);
            builder.suggests(suggestions);
            executor(command, builder);
            return builder;
        }

        /**
         * Whether {@code rawSource} may use a flag here, and has no text that takes it: a client gets either the node
         * of the text or these, never both.
         */
        private boolean isUsable(Object rawSource) {
            S source = wrapCommandSource(rawSource);
            return flagVisibilities.stream().anyMatch(visibility -> visibility.test(source))
                           && textVisibilities.stream().noneMatch(visibility -> visibility.test(source));
        }

        @Override
        public boolean areTakenByText() {
            return positions.stream().anyMatch(this::isTextVisibleWithEveryFlag);
        }

        /** Whether the kinds of sender that have {@code text} are all that have one of the flags. */
        private boolean isForEveryFlag(Node<S> scope, Argument<S> text) {
            return HandlerAccess.ofOptional(dispatcher.config(), scope, text).hasSameSendersAs(handlers);
        }

        /** Whether nobody who may use one of the flags lacks the permission for the text, or is a sender without one. */
        private boolean isTextVisibleWithEveryFlag(ScopePosition<S> position) {
            Argument<S> text = textAt(position);
            if (text == null || !isForEveryFlag(position.scope().sourceNode(), text)) {
                return false;
            }
            if (command.isIgnoringACPerms()) {
                return true;
            }
            List<CommandPathway<S>> withText = new ArrayList<>();
            for (CommandPathway<S> pathway : position.scope().terminalPathways()) {
                if (isExecutableWith(pathway, text)) {
                    withText.add(pathway);
                }
            }
            return text.getPermissionsData().isEmpty()
                           && (withText.stream().anyMatch(pathway -> pathway.getPermissionsData().isEmpty())
                                       || flags.stream().noneMatch(flag -> isOfAPathwayOutside(withText, flag)));
        }

        private boolean isOfAPathwayOutside(List<CommandPathway<S>> withText, ProjectedFlag<S> flag) {
            return !withText.containsAll(flag.declaringPathways())
                           || handlers.anyPathway(pathway -> !withText.contains(pathway) && !flagsNamed(pathway, flag.name()).isEmpty());
        }
    }

    /** Which of {@code flags} {@code token} stands for, resolved the way the core parser does. */
    private Set<FlagArgument<S>> resolveFlags(List<ProjectedFlag<S>> flags, String token) {
        return extractFlags(flags.stream().map(ProjectedFlag::owningPathway).toList(), token);
    }

    private Set<FlagArgument<S>> extractFlags(List<CommandPathway<S>> pathways, String token) {
        for (CommandPathway<S> pathway : pathways) {
            try {
                var found = pathway.getFlagExtractor().extract(token);
                if (!found.isEmpty()) {
                    return found;
                }
            } catch (CommandException ignored) {
                // Not a flag of this pathway; try the next one.
            }
        }
        return Set.of();
    }

    private boolean isCompleteFlag(List<ProjectedFlag<S>> flags, String token) {
        var resolved = resolveFlags(flags, token);
        return !resolved.isEmpty()
                       && (token.indexOf('=') >= 0 || resolved.stream().allMatch(FlagArgument::isSwitch));
    }

    private com.mojang.brigadier.arguments.ArgumentType<?> positionalType(
            ProjectedNode<S> scope,
            Argument<S> argument,
            @Nullable RegisteredType registered,
            BuildCache<S, ?> cache
    ) {
        boolean besideFlags = emitsFlagNodes(scope);
        Predicate<String> reserved =
                token -> besideFlags && Patterns.isInputFlag(token) && !resolveFlags(scope.flags(), token).isEmpty();
        if (registered != null) {
            return typeOfNode(argument, registered, reserved, cache);
        }
        return besideFlags ? getArgumentType(argument, reserved) : getArgumentType(argument);
    }

    /**
     * The registered type for the nodes of {@code argument}, or {@code null} if they get the same as without it.
     *
     * <p>A node that stands for a whole value of several words must be the only one that the server can follow there.
     * Otherwise there would be no completions for the next word of the value, or for what follows its first word: that is
     * another argument beside it, or what comes behind a shorter value.</p>
     */
    private @Nullable RegisteredType registeredTypeAt(Command<S> command, Argument<S> argument, BuildCache<S, ?> cache) {
        RegisteredType registered = registeredTypeOf(command, argument, cache);
        if (registered == null || !registered.wholeValue()) {
            return registered;
        }
        SortedSet<Integer> wordCounts = tokenCountsOf(argument);
        if (!cache.readWordByWord.contains(argument)) {
            return wordCounts.size() == 1 ? registered : null;
        }
        return wordCounts.last() == 1 ? registered.forOneWord() : null;
    }

    /**
     * What the author of the plugin has registered for {@code argument}. Greedy arguments stay greedy text: no other type
     * takes whatever they do.
     */
    private @Nullable RegisteredType registeredTypeOf(Command<S> command, Argument<S> argument, BuildCache<S, ?> cache) {
        return cache.registeredTypes.computeIfAbsent(argument, ignored -> Optional.ofNullable(createRegisteredType(command, argument)))
                       .orElse(null);
    }

    private @Nullable RegisteredType createRegisteredType(Command<S> command, Argument<S> argument) {
        BrigadierTypeRegistry.Entry<S> entry = argument.isCommand() || isGreedyArgument(argument) ? null : registeredTypes.find(argument);
        if (entry == null) {
            return null;
        }
        var type = entry.factory().create(argument);
        try {
            if (type == null) {
                throw new IllegalArgumentException("The factory returned null.");
            }
            var clientType = shared(clientTypeOf(type));
            if (takesRestOfLine(clientType)) {
                throw new IllegalArgumentException("It takes the rest of the line, but the argument is not greedy.");
            }
            return new RegisteredType(type, clientType, entry.nativeSuggestions(), !isOfBrigadier(clientType));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Cannot use the Brigadier type " + (type == null ? "null" : type.getClass().getName())
                                                       + " for the argument '" + argument.getName()
                                                       + "' of the command '/" + command.getName() + "'. " + e.getMessage(), e);
        }
    }

    /**
     * Creates the registered Brigadier types for the arguments of {@code command}, for platforms that only build the tree
     * later. The author of a plugin should learn about a wrong one where he registers the command.
     *
     * @throws IllegalArgumentException if one of them cannot be used
     * @since 4.5.0
     */
    protected final void checkRegisteredTypes(@NotNull Command<S> command) {
        checkRegisteredTypes(command, CommandTreeProjection.of(command).root());
    }

    private void checkRegisteredTypes(Command<S> command, ProjectedNode<S> scope) {
        createRegisteredType(command, scope.mainArgument());
        scope.optionalArguments().forEach(optional -> createRegisteredType(command, optional));
        scope.children().forEach(child -> checkRegisteredTypes(command, child));
    }

    private com.mojang.brigadier.arguments.ArgumentType<?> typeOfNode(
            Argument<S> argument,
            RegisteredType registered,
            Predicate<String> reserved,
            BuildCache<S, ?> cache
    ) {
        com.mojang.brigadier.arguments.ArgumentType<String> reader = registered.wholeValue()
                ? new WholeValueArgumentType(registered.clientType(), tokenCountsOf(argument).first(), reserved)
                : new PermissiveStringArgumentType(reserved);
        var type = describedAs(registered.clientType(), reader);
        cache.linker.takesMoreThanClientsKnow(type);
        if (registered.wholeValue()) {
            cache.wholeValues.put(type, argument);
        }
        return type;
    }

    /**
     * What clients get for a type from {@code brigadierType}, which has to be one that Minecraft knows. By default, those are
     * the types of Brigadier.
     *
     * @throws IllegalArgumentException if this platform cannot send {@code type}. The message says what to use instead
     * @since 4.5.0
     */
    protected com.mojang.brigadier.arguments.@NotNull ArgumentType<?> clientTypeOf(
            com.mojang.brigadier.arguments.@NotNull ArgumentType<?> type
    ) {
        if (isOfBrigadier(type)) {
            return type;
        }
        throw new IllegalArgumentException("Only the types of Brigadier can be sent to the players here, such as integer() or word().");
    }

    /** Nodes of overloads are joined if their types are equal, but some types of Brigadier do not know when they are. */
    private static com.mojang.brigadier.arguments.ArgumentType<?> shared(com.mojang.brigadier.arguments.ArgumentType<?> type) {
        if (type instanceof StringArgumentType string) {
            return switch (string.getType()) {
                case SINGLE_WORD -> WORD;
                case QUOTABLE_PHRASE -> STRING;
                case GREEDY_PHRASE -> type;
            };
        }
        return type instanceof BoolArgumentType ? BOOL : type;
    }

    /** Whether {@code type} is one that comes with Brigadier. Every platform can send those. */
    private static boolean isOfBrigadier(com.mojang.brigadier.arguments.ArgumentType<?> type) {
        return BRIGADIER_TYPES.contains(type.getClass());
    }

    /**
     * The type for a node that reads its input with {@code reader}, while clients get {@code clientType}. By default, this is
     * {@code clientType} itself, for platforms that do not read any input with the tree.
     *
     * @param clientType a type from {@link #clientTypeOf}
     * @param reader     takes every value that Imperat may accept, and leaves the flags beside the argument to their own nodes
     * @since 4.5.0
     */
    protected com.mojang.brigadier.arguments.@NotNull ArgumentType<?> describedAs(
            com.mojang.brigadier.arguments.@NotNull ArgumentType<?> clientType,
            com.mojang.brigadier.arguments.@NotNull ArgumentType<String> reader
    ) {
        return clientType;
    }

    private <BS> SuggestionProvider<BS> valueSuggestions(Command<S> command, Argument<S> argument, @Nullable RegisteredType registered) {
        return registered != null && registered.suggestions()
                       ? nativeSuggestionsOf(registered.type())
                       : createSuggestionProvider(command, argument);
    }

    /**
     * What {@code type}, a type that a plugin has registered with its own suggestions, suggests. A platform whose types
     * expect another source than the one of its commands can convert it here.
     *
     * @since 4.5.0
     */
    protected <BS> @NotNull SuggestionProvider<BS> nativeSuggestionsOf(com.mojang.brigadier.arguments.@NotNull ArgumentType<?> type) {
        return type::listSuggestions;
    }

    /**
     * The suggestions of {@link #valueSuggestions} for an argument of {@code scope}. The value in
     * {@code -name=value} is left to the flag nodes, if there are any beside it.
     */
    private <BS> SuggestionProvider<BS> positionalSuggestions(
            Command<S> command,
            ProjectedNode<S> scope,
            Argument<S> argument,
            @Nullable RegisteredType registered
    ) {
        SuggestionProvider<BS> suggestions = valueSuggestions(command, argument, registered);
        if (!emitsFlagNodes(scope) || !supportsFlagNodes()) {
            return suggestions;
        }
        return (context, builder) -> {
            String typed = builder.getRemaining();
            if (typed.startsWith("-") && !canStartAtCursor(valueStarts(command, context, typed), typed)) {
                // The flags were left to the text beside this node, and so is what follows them.
                return builder.buildFuture();
            }
            if (context.getInput().indexOf('=') < 0) {
                return suggestions.getSuggestions(context, builder);
            }
            SuggestionContext<S> ctx = createSuggestionContext(command, context, builder, argument);
            return isInlineFlag(ctx.getArgToComplete().value())
                           ? builder.buildFuture()
                           : suggestions.getSuggestions(context, builder);
        };
    }

    /**
     * The suggestions for {@code text}, an optional argument that takes the rest of the line, and for the flags that
     * have no nodes beside it. Once flags are typed, only the node of the text still fits the line, so it also suggests
     * what else may follow them.
     */
    private <BS> SuggestionProvider<BS> textAndFlagSuggestions(Command<S> command, ProjectedNode<S> scope, Argument<S> text) {
        SuggestionProvider<BS> textSuggestions = positionalSuggestions(command, scope, text, null);
        SuggestionProvider<BS> flagSuggestions = createFlagSuggestionProvider(command, BaseBrigadierManager::isFlagShaped);
        return (context, builder) -> {
            String typed = builder.getRemaining();
            Set<Integer> starts = valueStarts(command, context, typed);
            List<CompletableFuture<Suggestions>> answers = new ArrayList<>();
            for (int start : starts) {
                answers.add(textSuggestions.getSuggestions(context, builder.createOffset(builder.getStart() + start)));
            }
            if (starts.contains(0)) {
                answers.add(flagSuggestions.getSuggestions(context, builder));
            } else {
                // The other arguments beside the text suggest their first word themselves.
                boolean besideArguments = canStartAtCursor(starts, typed);
                boolean insideText = !besideArguments && !starts.isEmpty();
                // Imperat reads the flags and what follows them word by word, so this is only about the last word.
                SuggestionsBuilder lastWord = builder.createOffset(context.getInput().lastIndexOf(' ') + 1);
                SuggestionContext<S> ctx = createSuggestionContext(command, context, lastWord, null);
                answers.add(suggestFromTree(
                        command,
                        ctx,
                        alignToResolvedStart(builder, context.getInput(), ctx.getArgToComplete()),
                        argument -> argument != text && (argument.isCommand() || !besideArguments),
                        suggestion -> !insideText || !isFlagShaped(suggestion)
                ));
            }
            return CompletableFuture.allOf(answers.toArray(CompletableFuture[]::new)).thenApply(ignored ->
                    Suggestions.merge(context.getInput(), answers.stream().map(CompletableFuture::join).toList()));
        };
    }

    private static boolean isFlagShaped(String suggestion) {
        return suggestion.startsWith("-");
    }

    private static boolean isInlineFlag(@Nullable String token) {
        return token != null && token.indexOf('=') >= 0 && Patterns.isInputFlag(token);
    }

    /**
     * The type of a positional node that sits beside flag nodes. String-backed positionals
     * leave {@code reserved} tokens to those nodes; native types reject them on their own.
     */
    protected com.mojang.brigadier.arguments.@NotNull ArgumentType<?> getArgumentType(
            Argument<S> parameter,
            Predicate<String> reserved
    ) {
        var type = getArgumentType(parameter);
        return type instanceof PermissiveStringArgumentType ? new PermissiveStringArgumentType(reserved) : type;
    }

    /**
     * Suggestion provider for the node of {@code parameter}: what the argument's own provider answers, as far as it
     * starts with the typed text. A suggestion without a tooltip of its own shows the format of the argument.
     *
     * <p>If that provider has nothing to suggest, the format of the argument, such as {@code <target>}, takes its place
     * to tell the player what to type. It is gone as soon as anything is typed, because accepting a suggestion
     * replaces the typed text.</p>
     */
    protected @NotNull <BS> SuggestionProvider<BS> createSuggestionProvider(
            Command<S> command,
            Argument<S> parameter
    ) {

        return (context, builder) -> {
            SuggestionContext<S> ctx = createSuggestionContext(command, context, builder, parameter);
            CompletionArg arg = ctx.getArgToComplete();

            String paramFormat = parameter.format();
            Message tooltip = new LiteralMessage(paramFormat);

            // Realign suggestions to the actual arg-token start so the
            // client renders them at the cursor instead of overwriting
            // earlier tokens. Brigadier's default builder.start can be the
            // start of an earlier node (e.g. the literal) when parse picks
            // a different sibling — without this, suggestions silently get
            // dropped client-side because their replace-range is wrong.
            var alignedBuilder = alignToResolvedStart(builder, context.getInput(), arg);
            String prefix = arg.isEmpty() ? "" : arg.value().toLowerCase(Locale.ROOT);

            // Inline-flag partial (`-name=` / `-name=partial`) is structurally
            // a single token, so it falls into whichever ArgumentNode parses
            // any string — usually a sibling positional. The positional's
            // own suggester has no idea how to complete a flag value, so we
            // delegate to Imperat's tree suggester which DOES handle the
            // inline form natively (single-node flag completion).
            if (isInlineFlag(arg.value())) {
                // No default tooltip on purpose: the inline-flag catch-all
                // sibling node emits the same texts without one, and
                // Brigadier's merge only dedups suggestions that are
                // FULLY equal (text + range + tooltip). A tooltip here
                // would surface every inline value twice client-side.
                return suggestFromTree(command, ctx, alignedBuilder, argument -> true, suggestion -> true);
            }

            boolean nothingTyped = startsNewValue(command, context, builder.getRemaining());

            return suggestionsOf(
                    () -> dispatcher.config().getParameterSuggestionResolver(parameter).provideSuggestionsAsynchronously(ctx, parameter),
                    ctx,
                    "createSuggestionProvider"
            ).thenApply((results) -> {
                if (results.isEmpty()) {
                    List<Suggestion> placeholder = nothingTyped ? List.of(Suggestion.of(paramFormat)) : List.of();
                    return suggestionsAt(context.getInput(), context.getInput().length(), placeholder);
                }
                results
                        .stream()
                        .filter((candidate) ->
                                        prefix.isEmpty() || candidate.value().toLowerCase(Locale.ROOT).startsWith(prefix))
                        .forEachOrdered((result) -> suggest(alignedBuilder, result, tooltip));
                return alignedBuilder.build();
            });
        };
    }

    /**
     * Whether the next letter would be the first one of a value, for a node that is left with the end {@code typed} of
     * the line. Nothing may be typed there but flags, which a node gets when no other node takes them.
     *
     * <p>It is not enough that the word under the cursor is empty. That is also so behind a value the node does not
     * accept, inside an unfinished quote, and between two words of a greedy text.</p>
     */
    private boolean startsNewValue(Command<S> command, CommandContext<?> context, String typed) {
        return valueStarts(command, context, typed).stream().anyMatch(start -> typed.substring(start).isBlank());
    }

    /**
     * The offsets in the end {@code typed} of the line at which the first value may start: those that only have complete
     * flags before them. That can be more than one place, because the value of a flag may have several lengths. There is
     * none while the last flag still needs its value. A flag directly in front of the cursor may yet become another word.
     */
    private Set<Integer> valueStarts(Command<S> command, CommandContext<?> context, String typed) {
        String line = context.getInput().substring(startOfCommand(command, context));
        List<CommandPathway<S>> pathways = pathwaysOf(resolveActiveScope(command, line).command());
        Set<Integer> starts = new TreeSet<>();
        // The numbers of the tokens that only have complete flags before them.
        SortedSet<Integer> behindFlags = new TreeSet<>(Set.of(0));
        int start = 0;
        for (int index = 0; index <= behindFlags.last() && starts.size() < MAX_TEXT_STARTS; index++) {
            int token = start;
            while (token < typed.length() && Character.isWhitespace(typed.charAt(token))) {
                token++;
            }
            int end = token == typed.length() ? token : StringUtils.endOfToken(typed, token);
            if (behindFlags.contains(index)) {
                Set<FlagArgument<S>> flags = end < typed.length() ? flagsOf(pathways, typed.substring(token, end)) : Set.of();
                if (flags.isEmpty()) {
                    starts.add(start);
                } else {
                    for (int length : Patterns.inlineFlagValue(typed.substring(token, end)) == null ? valueTokenCounts(flags) : Set.of(0)) {
                        behindFlags.add(index + 1 + length);
                    }
                }
            }
            if (end == typed.length()) {
                break;
            }
            // One space separates two tokens. Any other belongs to what follows it.
            start = end + 1;
        }
        return starts;
    }

    private Set<FlagArgument<S>> flagsOf(List<CommandPathway<S>> pathways, String token) {
        return Patterns.isInputFlag(token) ? extractFlags(pathways, token) : Set.of();
    }

    /** Whether the word at the end of {@code typed} may be the first one of a value, see {@link #valueStarts}. */
    private static boolean canStartAtCursor(Set<Integer> starts, String typed) {
        return starts.contains(0) || starts.stream().anyMatch(start -> typed.substring(start).stripLeading().indexOf(' ') < 0);
    }

    private HandlerAccess<S> handlersOf(ProjectedFlag<S> flag, ProjectedNode<S> scope) {
        return HandlerAccess.ofFlag(dispatcher.config(), scope.sourceNode(), flag.name(), flag.declaringPathways());
    }

    private Predicate<S> flagVisibility(Command<S> rootCommand, ProjectedFlag<S> flag, HandlerAccess<S> handlers) {
        return source -> isFlagPermitted(rootCommand, flag, handlers, source)
                                 && isOpenTo(source, handlers, rootCommand.isIgnoringACPerms());
    }

    /** One pathway with the flag that the source may use is enough, be it an overload here or a subcommand below. */
    private boolean isFlagPermitted(Command<S> rootCommand, ProjectedFlag<S> flag, HandlerAccess<S> handlers, S source) {
        if (rootCommand.isIgnoringACPerms()) {
            return true;
        }
        Predicate<CommandPathway<S>> isPermitted = pathway -> isFlagPermitted(pathway, flag.name(), source);
        return flag.declaringPathways().stream().anyMatch(isPermitted) || handlers.anyPathway(isPermitted);
    }

    /** The permissions that {@link #isFlagPermitted} asks for, for each pathway with the flag. */
    private List<Visibility.Way> waysTo(Command<S> rootCommand, ProjectedFlag<S> flag, HandlerAccess<S> handlers) {
        if (rootCommand.isIgnoringACPerms()) {
            return List.of(new Visibility.Way(List.of(), handlers));
        }
        return Stream.concat(flag.declaringPathways().stream(), handlers.pathways().stream())
                       .distinct()
                       .flatMap(pathway -> flagsNamed(pathway, flag.name()).stream()
                                                   .map(own -> new Visibility.Way(List.of(pathway, own), handlers)))
                       .toList();
    }

    /** Whether the pathway has such a flag and the source the permissions for both. */
    private boolean isFlagPermitted(CommandPathway<S> pathway, String name, S source) {
        var checker = dispatcher.config().getPermissionChecker();
        return checker.hasPermission(source, pathway)
                       && flagsNamed(pathway, name).stream().anyMatch(flag -> checker.hasPermission(source, flag));
    }

    private static <S extends CommandSource> List<FlagArgument<S>> flagsNamed(CommandPathway<S> pathway, String name) {
        return pathway.getFlagExtractor().getRegisteredFlags().stream()
                       .filter(flag -> flag.getName().equalsIgnoreCase(name))
                       .toList();
    }

    private @NotNull SuggestionContext<S> createSuggestionContext(
            Command<S> command,
            CommandContext<?> context,
            SuggestionsBuilder builder,
            @Nullable Argument<S> parameter
    ) {
        int commandStart = startOfCommand(command, context);
        String input = context.getInput().substring(commandStart);
        int nodeStart = builder.getStart() - commandStart;
        if (parameter == null) {
            parameter = findActiveGreedyArgument(command, input, nodeStart);
        }
        S source = wrapCommandSource(context.getSource());
        int firstSpaceIndex = input.indexOf(' ');
        String label = firstSpaceIndex == -1 ? input : input.substring(0, firstSpaceIndex);
        boolean endsWithSpace = !input.isEmpty() && Character.isWhitespace(input.charAt(input.length() - 1));
        int argumentsStart = firstSpaceIndex == -1 ? input.length() : firstSpaceIndex + 1;

        ArgumentInput args;
        // A flag-shaped token at the tail of the input (`-name`, `--name`,
        // `-name=value` — under the cursor OR just completed with a trailing
        // space) must NOT be joined into a greedy span: the completion
        // target is flag-land, and the tree suggester's flag paths (name
        // filtering, value completion, inline assignment) only fire when
        // the input is tokenized the way the core autocompleter tokenizes.
        boolean flagShapedTail = lastTokenIsFlagShaped(input);
        if (!flagShapedTail && parameter != null && (parameter.isGreedy() || parameter.type().isGreedy(parameter))) {
            if (nodeStart >= argumentsStart && nodeStart <= input.length()) {
                String preceding = input.substring(argumentsStart, nodeStart);
                args = ArgumentInput.parse(preceding);
                String greedyValue = input.substring(nodeStart);
                args.add(greedyValue);
            } else {
                int argumentsEnd = endsWithSpace ? input.length() - 1 : input.length();
                String argumentsSection = argumentsStart >= argumentsEnd
                                                  ? ""
                                                  : input.substring(argumentsStart, argumentsEnd);
                args = ArgumentInput.parseAutoCompletion(argumentsSection, endsWithSpace);
            }
        } else {
            int argumentsEnd = endsWithSpace ? input.length() - 1 : input.length();
            String argumentsSection = argumentsStart >= argumentsEnd
                                              ? ""
                                              : input.substring(argumentsStart, argumentsEnd);
            args = ArgumentInput.parseAutoCompletion(argumentsSection, endsWithSpace);
        }

        return dispatcher.config().getContextFactory().createSuggestionContext(dispatcher, source, command, label, args);
    }

    /**
     * True when the last whitespace-delimited token of {@code input} (the
     * token under the cursor — so only when the input does NOT end with a
     * space) is an inline flag assignment.
     */
    private boolean lastTokenIsFlagShaped(String input) {
        int end = input.length();
        while (end > 0 && Character.isWhitespace(input.charAt(end - 1))) {
            end--;
        }
        if (end == 0) {
            return false;
        }
        // With a trailing space the cursor targets a NEW token and the check
        // applies to the just-completed one: a flag right before the cursor
        // means the next position is a flag value (or, for a switch, more
        // flags) — not greedy text. Without a trailing space this inspects
        // the partial token under the cursor itself.
        int start = end;
        while (start > 0 && !Character.isWhitespace(input.charAt(start - 1))) {
            start--;
        }
        return Patterns.isInputFlag(input.substring(start, end));
    }

    /**
     * Realigns {@code builder} so every emitted suggestion range is safe
     * for the client to apply against the visible text.
     *
     * <p>Two cases must be handled differently because the client
     * appends a trailing space for the empty-arg completion slot:</p>
     * <ul>
     * <li><b>Empty argument:</b> the insertion point must sit right
     * after the trailing space ({@code rawInput.length()}). Placing
     * it at the stripped length would glue the completion to the
     * command word ({@code /msgMyPlayerName}).</li>
     * <li><b>Non-empty partial token:</b> the range must replace
     * exactly the partial token and ignore any trailing space the
     * client appended, so {@code -sc} becomes {@code -sc castle}
     * and not {@code -sccastle }.</li>
     * </ul>
     * In both cases {@code start <= builder.getInput().length()} holds,
     * so no inverted ({@code start > end}) range is ever produced —
     * that is what caused the original
     * {@code StringIndexOutOfBoundsException} (e.g. inverted substring
     * range {@code Range [24, 19)}).</ul>
     */
    private SuggestionsBuilder alignToResolvedStart(
            SuggestionsBuilder builder,
            String rawInput,
            CompletionArg arg
    ) {
        String visibleInput = stripTrailingWhitespace(rawInput);
        if (arg.isEmpty()) {
            // Insert right after the trailing space the client sent/typed.
            return new SuggestionsBuilder(rawInput, rawInput.length());
        }
        // Replace exactly the partial token, ignoring any trailing space.
        int start = Math.max(0, visibleInput.length() - arg.value().length());
        return new SuggestionsBuilder(visibleInput, start);
    }

    private String stripTrailingWhitespace(String input) {
        int end = input.length();
        while (end > 0 && Character.isWhitespace(input.charAt(end - 1))) {
            end--;
        }
        return input.substring(0, end);
    }

    /**
     * Called before a line of {@code command} is executed, for a platform that publishes its commands before they can run.
     *
     * @throws CommandSyntaxException if the command cannot run now. The server shows the message to the sender, and a
     *         command that runs this one, such as {@code /function}, sees it fail.
     * @since 4.5.0
     */
    protected void checkAvailable(@NotNull Command<S> command) throws CommandSyntaxException {
    }

    private void executor(Command<S> rootCommand, ArgumentBuilder<?, ?> builder) {
        builder.executes((context) -> {
            checkAvailable(rootCommand);
            S sender = this.wrapCommandSource(context.getSource());
            // Behind a redirect, such as the one of /execute as Steve run, the input is still the whole line.
            String ownPartOfLine = context.getInput().substring(startOfCommand(rootCommand, context), context.getRange().getEnd());
            dispatcher.execute(sender, ownPartOfLine);
            return com.mojang.brigadier.Command.SINGLE_SUCCESS;
        });
    }

    /**
     * Where the part of the line starts that belongs to {@code rootCommand}: at its label, behind the slash or behind
     * what a command such as {@code /execute as Steve run} has before it.
     *
     * <p>Every redirect starts a new context. The last one at the root of the dispatcher starts with the label of the
     * command. A suggestion provider gets all contexts of the line, but a command only gets the last one. If that starts
     * behind the value of a flag, or behind a label that leads to the node of another, the label is looked for in the
     * text before it.</p>
     */
    private int startOfCommand(Command<S> rootCommand, CommandContext<?> context) {
        CommandContext<?> atRoot = null;
        for (CommandContext<?> part = context; part != null; part = part.getChild()) {
            if (part.getRootNode() instanceof RootCommandNode) {
                atRoot = part;
            }
        }
        return atRoot != null
                       ? atRoot.getRange().getStart()
                       : findLabel(rootCommand, context.getInput(), context.getRange().getStart());
    }

    /**
     * Where the label of {@code rootCommand} starts that belongs to the context at {@code contextStart}. A player or
     * an objective before it may have the same name, so a label that opens the line or follows {@code run} comes first.
     *
     * @return the start of the line when there is no label
     */
    private int findLabel(Command<S> rootCommand, String line, int contextStart) {
        int firstMatch = 0;
        boolean opensCommand = true;
        for (int start = line.startsWith("/") ? 1 : 0; start < contextStart; start = line.indexOf(' ', start) + 1) {
            String word = line.substring(start, line.indexOf(' ', start));
            if (isLabelOf(rootCommand, word)) {
                if (opensCommand) {
                    return start;
                }
                if (firstMatch == 0) {
                    firstMatch = start;
                }
            }
            opensCommand = word.equals("run");
        }
        return firstMatch;
    }

    /** Whether a line that starts with {@code word} runs {@code command}. Platforms also accept {@code namespace:name}. */
    private boolean isLabelOf(Command<S> command, String word) {
        return command.hasName(word) || command.hasName(StringUtils.stripNamespace(word));
    }

    /**
     * Argument type for the {@code <switch>} and {@code <flag>} nodes — consumes a
     * flag-shaped token that {@code accepted} allows. Default is the platform-agnostic
     * {@link FlagTokenArgumentType}. Backends whose registrar rejects raw
     * Brigadier types (e.g. modern Paper's {@code Commands} API requires
     * {@code CustomArgumentType} wrappers) MUST override to return a wrapped
     * instance — or {@code null} to skip flag nodes entirely (flags then
     * render red client-side but execution and server-side completions still
     * work).
     */
    protected @Nullable com.mojang.brigadier.arguments.ArgumentType<?> flagTokenArgumentType(Predicate<String> accepted) {
        return new FlagTokenArgumentType(accepted);
    }

    /**
     * Argument type for the {@code <flag_value>} node that follows
     * the {@code <flag>} node. Generic across all of a scope's flags, so the default is a
     * {@link PermissiveStringArgumentType} — any single token. Must be a new
     * instance on every call: servers tell such nodes apart by their types. Value
     * completions come from the Imperat tree suggester, which resolves the
     * actual flag from the input. Backends needing wrapped types (modern
     * Paper) should override accordingly.
     */
    protected com.mojang.brigadier.arguments.@NotNull ArgumentType<?> flagValueArgumentType() {
        return new PermissiveStringArgumentType();
    }

    /**
     * The type for a node that takes the same input as one of {@code type}, but that leaves its completions to another node
     * at the same position. Before Minecraft 26.4, servers only send one of two nodes that are equal, whether they ask the
     * server or not. Apart from the name and what follows, they compare the types as the client gets them. So this must be
     * another one there.
     *
     * @param type the type of a node that asks the server for completions
     * @return the other type, or {@code null} if there is none that fits. The node asks then, rather than one with a type
     *         that has another, and gets another name if it cannot ask.
     * @since 4.5.0
     */
    protected @Nullable com.mojang.brigadier.arguments.ArgumentType<?> silentArgumentType(
            com.mojang.brigadier.arguments.@NotNull ArgumentType<?> type
    ) {
        if (type instanceof PermissiveStringArgumentType word) {
            return word.copy();
        }
        return type instanceof FlagTokenArgumentType flag ? flag.copy() : null;
    }

    /**
     * Whether clients ask the server for the completions of {@code type} even if the node has no suggestions. Of several
     * arguments at the same position, such a one is the one that asks.
     *
     * @since 4.5.0
     */
    protected boolean asksAnyway(com.mojang.brigadier.arguments.@NotNull ArgumentType<?> type) {
        return false;
    }

    /**
     * Resolves the Brigadier {@link com.mojang.brigadier.arguments.ArgumentType}
     * for a positional string {@link Argument}. Greedy parameters use
     * {@link StringArgumentType#greedyString()} (consumes all remaining
     * input). Non-greedy parameters use {@link PermissiveStringArgumentType},
     * which accepts a single whitespace-delimited token with no character
     * restrictions, unlike Brigadier's stock {@code string()} which rejects
     * characters outside {@code [0-9A-Za-z._-+]}.
     */
    protected com.mojang.brigadier.arguments.ArgumentType<String> getStringArgType(Argument<S> parameter) {
        if (parameter.isGreedy()) {
            return StringArgumentType.greedyString();
        } else {
            return new PermissiveStringArgumentType();
        }
    }

    private @Nullable Argument<S> findActiveGreedyArgument(
            Command<S> command,
            String input,
            int nodeStart
    ) {
        ActiveScope<S> scope = resolveActiveScope(command, input);
        Command<S> activeCommand = scope.command();
        int activeArgsStart = scope.argsStart();

        // Locate the greedy argument and count the POSITIONAL arguments that
        // precede it — command literals and flags are excluded because the
        // typed-token count below also excludes them. (The previous raw-index
        // count included the leading subcommand literal, so the comparison
        // could never match for subcommand-scoped greedy args.)
        Argument<S> greedyArg = null;
        int precedingExpected = 0;
        for (CommandPathway<S> pathway : activeCommand.getDedicatedPathways()) {
            int positionals = 0;
            for (Argument<S> argument : pathway.getArguments()) {
                if (argument.isCommand() || argument.isFlag()) {
                    continue;
                }
                if (argument.isGreedy() || argument.type().isGreedy(argument)) {
                    greedyArg = argument;
                    precedingExpected = positionals;
                    break;
                }
                positionals++;
            }
            if (greedyArg != null) {
                break;
            }
        }
        if (greedyArg == null) {
            return null;
        }

        if (nodeStart < activeArgsStart) {
            return null;
        }

        boolean precedingIsValueFlag = false;
        int lastPos = nodeStart - 1;
        while (lastPos >= activeArgsStart && Character.isWhitespace(input.charAt(lastPos))) {
            lastPos--;
        }
        if (lastPos >= activeArgsStart) {
            int tokenStart = lastPos;
            while (tokenStart > activeArgsStart && !Character.isWhitespace(input.charAt(tokenStart - 1))) {
                tokenStart--;
            }
            String precedingToken = input.substring(tokenStart, lastPos + 1);
            if (precedingToken.startsWith("-") && isValueFlag(activeCommand, precedingToken)) {
                precedingIsValueFlag = true;
            }
        }
        if (precedingIsValueFlag) {
            return null;
        }

        String precedingSection = input.substring(activeArgsStart, Math.min(nodeStart, input.length()));
        ArgumentInput precedingArgs = ArgumentInput.parse(precedingSection);
        int actualPositionalCount = 0;
        for (int i = 0; i < precedingArgs.size(); i++) {
            String arg = precedingArgs.get(i);
            if (arg != null && arg.startsWith("-")) {
                if (isValueFlag(activeCommand, arg)) {
                    i++; // Skip the flag's value
                }
            } else {
                actualPositionalCount++;
            }
        }
        return actualPositionalCount >= precedingExpected ? greedyArg : null;
    }

    /**
     * Walks whitespace tokens of {@code input} (which starts at the label of the
     * command) against the command tree's literal children — aliases
     * included via {@link Command#hasName} — returning the deepest command
     * reached plus the char offset where its arguments begin.
     *
     * <p>Token-position based, replacing the previous
     * {@code String#indexOf(name)} arithmetic which broke in two ways: a
     * subcommand reached via an ALIAS had the primary name's length added at
     * the alias's index (offset landing mid-token), and a name occurring as a
     * substring of an earlier token anchored the offset to the wrong place.
     * Walking tree literals (instead of a {@code getSubCommand} name lookup)
     * also keeps the descent position-aware: a positional token stops the
     * walk rather than matching a same-named subcommand attached elsewhere
     * in the command.</p>
     */
    private ActiveScope<S> resolveActiveScope(Command<S> rootCommand, String input) {
        int length = input.length();
        int pos = 0;
        while (pos < length && Character.isWhitespace(input.charAt(pos))) {
            pos++;
        }
        int labelStart = pos;
        while (pos < length && !Character.isWhitespace(input.charAt(pos))) {
            pos++;
        }
        if (!isLabelOf(rootCommand, input.substring(labelStart, pos))) {
            // Input doesn't lead with the command label — treat every token
            // as an argument of the root scope.
            return new ActiveScope<>(rootCommand, labelStart);
        }

        Node<S> node = rootCommand.tree().rootNode();
        Command<S> active = rootCommand;
        while (pos < length && Character.isWhitespace(input.charAt(pos))) {
            pos++;
        }
        int argsStart = pos;

        while (pos < length) {
            int tokenStart = pos;
            while (pos < length && !Character.isWhitespace(input.charAt(pos))) {
                pos++;
            }
            String token = input.substring(tokenStart, pos);

            Node<S> matched = null;
            for (Node<S> child : node.getChildren()) {
                Argument<S> main = child.getMainArgument();
                if (main.isCommand() && main.asCommand().hasName(token)) {
                    matched = child;
                    break;
                }
            }
            if (matched == null) {
                break;
            }
            node = matched;
            active = matched.getMainArgument().asCommand();
            while (pos < length && Character.isWhitespace(input.charAt(pos))) {
                pos++;
            }
            argsStart = pos;
        }
        return new ActiveScope<>(active, argsStart);
    }

    private record ActiveScope<S extends CommandSource>(Command<S> command, int argsStart) {
    }

    /**
     * Default pathway included: a custom global-default pathway may carry
     * flags of its own (mirrors the core suggester's effectivePathways).
     */
    private List<CommandPathway<S>> pathwaysOf(Command<S> command) {
        List<CommandPathway<S>> pathways = new ArrayList<>(command.getDedicatedPathways());
        pathways.add(command.getDefaultPathway());
        return pathways;
    }

    private boolean isValueFlag(Command<S> activeCommand, String token) {
        String name = token;
        while (name.startsWith("-")) {
            name = name.substring(1);
        }
        final String finalName = name;
        for (CommandPathway<S> pathway : pathwaysOf(activeCommand)) {
            for (FlagArgument<S> flag : pathway.getFlagExtractor().getRegisteredFlags()) {
                if (flag.getName().equalsIgnoreCase(finalName) || flag.flagData().aliases().stream().anyMatch(alias -> alias.equalsIgnoreCase(finalName))) {
                    return !flag.isSwitch();
                }
            }
        }
        return false;
    }

}
