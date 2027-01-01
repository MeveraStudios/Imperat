package studio.mevera.imperat.command.tree;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.suggestions.Suggestion;
import studio.mevera.imperat.command.tree.help.HelpQuery;
import studio.mevera.imperat.command.tree.help.HelpResult;
import studio.mevera.imperat.command.tree.walk.ClosestPathwayFinder;
import studio.mevera.imperat.command.tree.walk.NamedTreeParser;
import studio.mevera.imperat.command.tree.walk.TreeHelpQuery;
import studio.mevera.imperat.command.tree.walk.TreeParser;
import studio.mevera.imperat.command.tree.walk.TreeSuggester;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.context.NamedArgumentInput;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.context.internal.ParseAttempt;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.util.TypeUtility;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/**
 * N-ary tree representation of a {@link Command}. Acts as a façade over the
 * walk strategies in {@code command.tree.walk}:
 * <ul>
 *   <li>{@link TreeParser} — DFS execution + scoring + candidate admission.</li>
 *   <li>{@link NamedTreeParser} — the same for input that arrives by argument name.</li>
 *   <li>{@link TreeSuggester} — tab-completion walk reusing the same scoring.</li>
 *   <li>{@link TreeHelpQuery} — help index built from the {@link Command}
 *       hierarchy (not the parse tree).</li>
 *   <li>{@link ClosestPathwayFinder} — closest-usage resolution for syntax
 *       error reporting.</li>
 * </ul>
 *
 * <p>This class owns construction (parseUsage / parseSubTree) and delegates
 * traversal. Behaviour is identical to the previous monolithic implementation;
 * the split exists purely to bound complexity and make each concern testable
 * in isolation.</p>
 *
 * @param <S> the command source type
 */
public final class SuperCommandTree<S extends CommandSource> implements CommandTree<S> {

    final Node<S> root;
    private final TreeParser<S> parser;
    private final NamedTreeParser<S> namedParser;
    private final TreeSuggester<S> suggester;
    private final TreeHelpQuery<S> helpQuery;
    private final ClosestPathwayFinder<S> closestFinder;
    private int size;

    public SuperCommandTree(ImperatConfig<S> imperatConfig, Command<S> command) {
        this.root = new Node<>(null, command.getDefaultPathway(), command);
        this.root.addTerminalPathway(command.getDefaultPathway());
        this.size = 1;
        this.parser = new TreeParser<>(root);
        this.namedParser = new NamedTreeParser<>(root, parser);
        this.suggester = new TreeSuggester<>(root, imperatConfig);
        this.helpQuery = new TreeHelpQuery<>(root);
        this.closestFinder = new ClosestPathwayFinder<>(root);
    }

    private static <S extends CommandSource> int subTreeSize(CommandTree<S> tree) {
        if (tree instanceof SuperCommandTree<S> sct) {
            return sct.size;
        }
        return countNodes(tree.rootNode());
    }

    private static <S extends CommandSource> int countNodes(Node<S> node) {
        int count = 1;
        for (Node<S> child : node.children) {
            count += countNodes(child);
        }
        return count;
    }

    // ------------------------------------------------------------------
    // Tree construction
    // ------------------------------------------------------------------

    @Override
    public @NotNull Node<S> rootNode() {
        return root;
    }

    @Override
    public int size() {
        return size;
    }

    /**
     * Walks the pathway's required arguments to build the tree spine, then
     * attaches the pathway's tail optionals to the leaf. The pathway invariant
     * (no optional before required) is enforced in
     * {@link CommandPathway#addArguments}, so this method does not need to
     * track interleaving.
     */
    @Override
    public void parseUsage(@NotNull CommandPathway<S> usage) {
        Node<S> current = root;

        for (Argument<S> arg : usage.getRequiredArguments()) {
            Node<S> child = current.children.stream()
                    .filter((n) -> sharesNode(n.main, arg))
                    .findFirst()
                    .orElse(null);
            if (child == null) {
                child = new Node<>(current, usage, arg);
                current.children.add(child);
                size++;
            }
            current = child;
        }
        attachOptionals(current, usage.getTailOptionalArguments());
        current.addTerminalPathway(usage);
    }

    private void attachOptionals(Node<S> node, List<Argument<S>> optionals) {
        if (optionals.isEmpty()) {
            return;
        }
        for (Argument<S> opt : optionals) {
            boolean exists = node.optionals.stream()
                                     .anyMatch(o -> o.getName().equals(opt.getName()));
            if (!exists) {
                node.optionals.add(opt);
            }
        }
    }

    /**
     * Two declarations share one parser only if they agree on the name and, for
     * anything other than a command literal, on the value type.
     */
    private static <S extends CommandSource> boolean sharesNode(Argument<S> first, Argument<S> second) {
        if (!first.getName().equals(second.getName())) {
            return false;
        }
        if (first.isCommand() || second.isCommand()) {
            return first.isCommand() && second.isCommand();
        }
        return TypeUtility.matches(first.valueType(), second.valueType());
    }

    /**
     * Attaches the root of {@code subTree} as a child of the node inside this
     * tree whose {@code main.format()} equals {@code attachmentNode}.
     */
    @Override
    public void parseSubTree(@NotNull CommandTree<S> subTree, String attachmentNode) {
        Node<S> target;
        if (attachmentNode == null || attachmentNode.isBlank()) {
            target = root;
        } else {
            target = findByFormat(root, attachmentNode);
        }
        if (target == null) {
            throw new IllegalArgumentException(
                    "No node with format '" + attachmentNode + "' in tree for command '"
                            + root.main.format() + "'");
        }
        Node<S> subRoot = subTree.rootNode();
        target.children.add(subRoot);
        subRoot.parent = target;
        size += subTreeSize(subTree);
    }

    private @Nullable Node<S> findByFormat(Node<S> node, String format) {
        if (node.main.format().equals(format)
                    || node.optionals.stream().anyMatch(optional -> optional.format().equals(format))) {
            return node;
        }
        for (Node<S> child : node.children) {
            Node<S> found = findByFormat(child, format);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * Remembers the nodes of this tree and what they hold.
     *
     * @return drops whatever was added since, when run
     * @since 4.5.0
     */
    @ApiStatus.Internal
    public Runnable snapshot() {
        int knownSize = size;
        Runnable nodes = root.snapshot();
        return () -> {
            nodes.run();
            size = knownSize;
        };
    }

    // ------------------------------------------------------------------
    // Walk delegation
    // ------------------------------------------------------------------

    @Override
    public @NotNull CommandTreeMatch<S> execute(ExecutionContext<S> context, @NotNull ArgumentInput input)
            throws CommandException {
        // A parse that ends up in no result, such as the probe of a greedy argument, belongs to the walk itself.
        try (var ignored = ParseAttempt.enter(new ParseAttempt(context))) {
            if (input instanceof NamedArgumentInput named && !named.isRewritten()) {
                return namedParser.execute(context, named);
            }
            return parser.execute(context, input);
        }
    }

    @Override
    public @NotNull List<String> tabComplete(@NotNull SuggestionContext<S> context) {
        return suggester.tabComplete(context);
    }

    @Override
    public @NotNull CompletableFuture<List<String>> tabCompleteAsync(@NotNull SuggestionContext<S> context) {
        return suggester.tabCompleteAsync(context);
    }

    @Override
    public @NotNull CompletableFuture<List<String>> tabCompleteAsync(
            @NotNull SuggestionContext<S> context,
            @NotNull Predicate<? super Argument<S>> included
    ) {
        return suggester.tabCompleteAsync(context, included);
    }

    @Override
    public @NotNull CompletableFuture<List<Suggestion>> tabCompleteWithTooltips(
            @NotNull SuggestionContext<S> context,
            @NotNull Predicate<? super Argument<S>> included
    ) {
        return suggester.tabCompleteWithTooltips(context, included);
    }

    @Override
    public @NotNull List<String> tabCompleteRaw(@NotNull SuggestionContext<S> context) {
        return suggester.tabCompleteRaw(context);
    }

    @Override
    public @NotNull CompletableFuture<List<String>> tabCompleteRawAsync(@NotNull SuggestionContext<S> context) {
        return suggester.tabCompleteRawAsync(context);
    }

    @Override
    public @NotNull CompletableFuture<List<Suggestion>> tabCompleteRawWithTooltips(@NotNull SuggestionContext<S> context) {
        return suggester.tabCompleteRawWithTooltips(context);
    }

    @Override
    public HelpResult<S> queryHelp(@NotNull HelpQuery<S> query) {
        return helpQuery.query(query);
    }

    @Override
    public @NotNull CommandPathway<S> getClosestPathwayToContext(CommandContext<S> context, CommandTreeMatch<S> treeMatch) {
        return closestFinder.find(context, treeMatch);
    }
}
