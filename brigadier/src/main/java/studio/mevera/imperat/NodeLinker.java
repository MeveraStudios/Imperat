package studio.mevera.imperat;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.context.CommandSource;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Puts nodes below their parent without leaving name clashes to Brigadier.
 *
 * <p>Brigadier identifies siblings by name. Adding a second node of the same name changes the first
 * one: it adopts the children of the second and drops its type and requirement. That loses a
 * subcommand or an argument when the two have nothing in common, and since built nodes are shared
 * between parents, it can even make a node its own descendant. The linker never changes a built
 * node. It joins overloads in a new node when one node can stand for both, and numbers an argument
 * that only happens to share its name with something else.</p>
 *
 * <p>It also remembers which scopes continue after each node, through every copy it makes.</p>
 */
final class NodeLinker<S extends CommandSource, BS> {

    /** There is no such number. */
    private static final ArgumentType<Integer> NO_INPUT = IntegerArgumentType.integer(1, 0);

    private final ArgumentType<?> anyWord;
    private final Set<ArgumentType<?>> lenientTypes = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<ArgumentType<?>> typesBesideOthers = Collections.newSetFromMap(new IdentityHashMap<>());
    private final boolean leadOnTogether;
    private final Map<CommandNode<BS>, Set<ScopePosition<S>>> positions = new IdentityHashMap<>();
    /** Joined nodes by their two origins, so that parents keep sharing the result. */
    private final Map<CommandNode<BS>, Map<CommandNode<BS>, CommandNode<BS>>> joined = new IdentityHashMap<>();
    /** The results of {@link #leadOnTogether} by the nodes they were made from, for the same reason. */
    private final Map<List<Integer>, List<CommandNode<BS>>> leadingOn = new HashMap<>();
    private final Map<CommandNode<BS>, Integer> ids = new IdentityHashMap<>();

    /**
     * @param anyWord        what the platform uses for an argument that takes a word of any kind
     * @param leadOnTogether whether clients read the tree as it is, see {@link #leadOnTogether}
     */
    NodeLinker(ArgumentType<?> anyWord, boolean leadOnTogether) {
        this.anyWord = anyWord;
        this.leadOnTogether = leadOnTogether;
    }

    /**
     * Tells that the server takes any input for {@code type}, this very object, while clients only take what fits the type
     * that they get for it.
     */
    void takesMoreThanClientsKnow(ArgumentType<?> type) {
        lenientTypes.add(type);
    }

    /** The types, these very objects, of all nodes that have been linked beside the node of another argument. */
    Set<ArgumentType<?>> typesBesideOthers() {
        return typesBesideOthers;
    }

    /** Every node after which the arguments, subcommands and flags of some scopes may be typed. */
    Map<CommandNode<BS>, Set<ScopePosition<S>>> positions() {
        return positions;
    }

    void continueAfter(CommandNode<BS> node, Collection<ScopePosition<S>> continuing) {
        if (!continuing.isEmpty()) {
            positions.computeIfAbsent(node, ignored -> new LinkedHashSet<>()).addAll(continuing);
        }
    }

    /** Adds {@code children}, in order, to {@code parent}, which must not have any yet. */
    void link(ArgumentBuilder<BS, ?> parent, Collection<CommandNode<BS>> children) {
        Set<String> names = namesOf(children);
        Set<String> literals = namesOf(children.stream().filter(LiteralCommandNode.class::isInstance).toList());
        Map<String, CommandNode<BS>> linked = new LinkedHashMap<>();
        for (CommandNode<BS> child : children) {
            String name = child.getName();
            if (child instanceof ArgumentCommandNode<BS, ?> argument) {
                name = firstFree(name, candidate -> {
                    // The player types the name of a literal, so the argument has to give way.
                    if (literals.contains(candidate)) {
                        return true;
                    }
                    // A sibling that is linked later keeps its own name, so a number must not take it.
                    return linked.get(candidate) instanceof ArgumentCommandNode<BS, ?> sibling
                                   ? !takeTheSameInput(sibling.getType(), argument.getType())
                                   : names.contains(candidate) && !candidate.equals(argument.getName());
                });
            }
            CommandNode<BS> sibling = linked.get(name);
            linked.put(name, sibling != null ? join(sibling, child) : renamed(child, name));
        }
        rememberSiblings(linked.values());
        Iterator<CommandNode<BS>> arguments = leadOnTogether(linked.values().stream().filter(NodeLinker::leadsOn).toList()).iterator();
        linked.values().forEach(child -> parent.then(leadsOn(child) ? arguments.next() : child));
    }

    private void rememberSiblings(Collection<CommandNode<BS>> nodes) {
        List<ArgumentType<?>> types = new ArrayList<>();
        for (CommandNode<BS> node : withoutDeadEnds(nodes)) {
            if (node instanceof ArgumentCommandNode<BS, ?> argument) {
                types.add(argument.getType());
            }
        }
        if (types.size() > 1) {
            typesBesideOthers.addAll(types);
        }
    }

    /** Whether something may follow the value of {@code node}, an argument. A text takes that as well. */
    private static boolean leadsOn(CommandNode<?> node) {
        return node instanceof ArgumentCommandNode<?, ?> argument && !BaseBrigadierManager.takesRestOfLine(argument.getType());
    }

    private boolean takesAnyWord(CommandNode<BS> node) {
        return node instanceof ArgumentCommandNode<BS, ?> argument && takesAnyWord(argument.getType());
    }

    private boolean serverTakesAnyInput(CommandNode<BS> node) {
        return node instanceof ArgumentCommandNode<BS, ?> argument
                       && (takesAnyWord(argument.getType()) || lenientTypes.contains(argument.getType()));
    }

    /**
     * The {@code arguments}, which are siblings, in the order in which Brigadier shall try them.
     *
     * <p>Overloads may have arguments of different names at the same position. Brigadier only follows one of those that take
     * the input, no matter which overload the player means. There would be no completions behind it, or only those of the
     * wrong overload. So the arguments that take any word come first, and the first one that the player can see also leads on
     * to what follows all others.</p>
     *
     * <p>The other ones of that kind are never followed then. A server sends a node once for every way that leads to it, so
     * they would double the command with every argument. That is why they are only hints, and lead nowhere.</p>
     *
     * <p>Arguments that take any input on the server alone come next, for the same reason: if there is none that takes any
     * word, the server follows the first of them. Clients may still follow another one of them, so none is only a hint.</p>
     */
    private List<CommandNode<BS>> leadOnTogether(List<CommandNode<BS>> arguments) {
        if (!leadOnTogether || arguments.size() < 2 || arguments.stream().noneMatch(this::serverTakesAnyInput)) {
            return arguments;
        }
        List<Integer> key = arguments.stream().map(argument -> ids.computeIfAbsent(argument, ignored -> ids.size())).toList();
        List<CommandNode<BS>> known = leadingOn.get(key);
        if (known != null) {
            return known;
        }
        List<CommandNode<BS>> ordered = arguments.stream().sorted(
                Comparator.<CommandNode<BS>, Boolean>comparing(argument -> !takesAnyWord(argument))
                        .thenComparing(argument -> !serverTakesAnyInput(argument))).toList();
        List<CommandNode<BS>> result = new ArrayList<>();
        CommandNode<BS> first = leadOnFor(ordered.get(0), ordered.subList(1, ordered.size()));
        result.add(first);
        List<Predicate<BS>> before = new ArrayList<>(List.of(first.getRequirement()));
        for (int i = 1; i < ordered.size(); i++) {
            CommandNode<BS> argument = ordered.get(i);
            CommandNode<BS> leading = argument;
            if (serverTakesAnyInput(argument)) {
                if (!Visibility.implies(argument.getRequirement(), before)) {
                    leading = leadOnFor(argument, ordered.subList(i + 1, ordered.size()));
                } else if (takesAnyWord(argument)) {
                    leading = copy(argument, argument.getRequirement(), List.of(), Set.of());
                }
                before.add(argument.getRequirement());
            }
            result.add(withDeadEnds(leading, argument, first));
        }
        leadingOn.put(key, result);
        return result;
    }

    /** A copy of {@code argument} that also leads on to what follows {@code others}. */
    private CommandNode<BS> leadOnFor(CommandNode<BS> argument, List<CommandNode<BS>> others) {
        List<CommandNode<BS>> children = new ArrayList<>(withoutDeadEnds(argument.getChildren()));
        Set<ScopePosition<S>> continuing = new LinkedHashSet<>(positionsAfter(argument));
        for (CommandNode<BS> other : others) {
            withoutDeadEnds(other.getChildren()).forEach(child -> children.add(onlyAfter(other, child)));
            continuing.addAll(positionsAfter(other));
        }
        return copy(argument, argument.getRequirement(), children, continuing);
    }

    /**
     * Brigadier prefers an argument with nothing behind it to one that leads on to something that does not take the input. A
     * client does not take a value with a colon, for example, or only the first word of a block position. So {@code argument}
     * gets an argument behind it as well, if it has none, and so does the last one of those that follow it. That one takes
     * nothing.
     *
     * @param origin what {@code argument} was made from
     * @param first  the argument that leads on to what follows all of its siblings
     */
    private CommandNode<BS> withDeadEnds(CommandNode<BS> argument, CommandNode<BS> origin, CommandNode<BS> first) {
        if (argument.getChildren().stream().noneMatch(ArgumentCommandNode.class::isInstance)) {
            String next = nameOfNext(origin, first);
            return next == null ? argument : withChild(argument, RequiredArgumentBuilder.<BS, Integer>argument(next, NO_INPUT).build());
        }
        CommandNode<BS> firstBehind = withoutDeadEnds(first.getChildren()).stream().filter(NodeLinker::leadsOn).findFirst().orElse(null);
        if (firstBehind == null) {
            return argument;
        }
        List<CommandNode<BS>> children = new ArrayList<>();
        boolean changed = false;
        for (CommandNode<BS> child : argument.getChildren()) {
            CommandNode<BS> result = leadsOn(child) && !isDeadEnd(child) ? withDeadEnds(child, child, firstBehind) : child;
            changed |= result != child;
            children.add(result);
        }
        return changed ? copy(argument, argument.getRequirement(), children, positionsAfter(argument)) : argument;
    }

    private CommandNode<BS> withChild(CommandNode<BS> node, CommandNode<BS> child) {
        List<CommandNode<BS>> children = new ArrayList<>(node.getChildren());
        children.add(child);
        return copy(node, node.getRequirement(), children, positionsAfter(node));
    }

    /** What a client shows behind {@code argument}: if possible what really follows it, or else what follows {@code first}. */
    private @Nullable String nameOfNext(CommandNode<BS> argument, CommandNode<BS> first) {
        return Stream.concat(argument.getChildren().stream(), first.getChildren().stream())
                       .filter(ArgumentCommandNode.class::isInstance)
                       .map(CommandNode::getName)
                       .findFirst()
                       .orElse(positionsAfter(first).stream().allMatch(position -> position.scope().flags().isEmpty()) ? null : "flag");
    }

    private static <BS> List<CommandNode<BS>> withoutDeadEnds(Collection<CommandNode<BS>> nodes) {
        return nodes.stream().filter(node -> !isDeadEnd(node)).toList();
    }

    private static boolean isDeadEnd(CommandNode<?> node) {
        return node instanceof ArgumentCommandNode<?, ?> argument && argument.getType() == NO_INPUT;
    }

    /** {@code child} for those who may use {@code argument}, since others also get there now. */
    private CommandNode<BS> onlyAfter(CommandNode<BS> argument, CommandNode<BS> child) {
        Predicate<BS> requirement = Visibility.both(child.getRequirement(), argument.getRequirement());
        return requirement == child.getRequirement()
                       ? child
                       : copy(child, requirement, child.getChildren(), positionsAfter(child));
    }

    CommandNode<BS> renamed(CommandNode<BS> node, String name) {
        return name.equals(node.getName())
                       ? node
                       : copy(node, builderLike(node, name), node.getRequirement(), node.getChildren(), positionsAfter(node));
    }

    private static <BS> ArgumentBuilder<BS, ?> builderLike(CommandNode<BS> node, String name) {
        return node instanceof ArgumentCommandNode<BS, ?> argument
                       ? argumentBuilder(argument, name, argument.getCustomSuggestions())
                       : LiteralArgumentBuilder.literal(name);
    }

    /** Whether one node can stand for both types. If in doubt it cannot: a number costs less than rejected input. */
    private boolean takeTheSameInput(ArgumentType<?> first, ArgumentType<?> second) {
        if (first instanceof StringArgumentType string && second instanceof StringArgumentType other) {
            return string.getType() == other.getType();
        }
        return first.equals(second) || (takesAnyWord(first) && takesAnyWord(second));
    }

    private boolean takesAnyWord(ArgumentType<?> type) {
        return type.getClass() == anyWord.getClass();
    }

    private CommandNode<BS> join(CommandNode<BS> first, CommandNode<BS> second) {
        if (first == second) {
            return first;
        }
        var joinedWithFirst = joined.computeIfAbsent(first, ignored -> new IdentityHashMap<>());
        CommandNode<BS> known = joinedWithFirst.get(second);
        if (known != null) {
            return known;
        }
        List<CommandNode<BS>> children = new ArrayList<>(withoutDeadEnds(first.getChildren()));
        children.addAll(withoutDeadEnds(second.getChildren()));
        Set<ScopePosition<S>> continuing = new LinkedHashSet<>(positionsAfter(first));
        continuing.addAll(positionsAfter(second));

        ArgumentBuilder<BS, ?> builder = first instanceof ArgumentCommandNode<BS, ?> argument
                                                 ? argumentBuilder(argument, argument.getName(), suggestionsOf(List.of(first, second)))
                                                 : LiteralArgumentBuilder.literal(first.getName());
        CommandNode<BS> result = copy(
                first, builder, first.getRequirement().or(second.getRequirement()), children, continuing
        );
        joinedWithFirst.put(second, result);
        return result;
    }

    /** What every node suggests that the source may use. As in Brigadier, a node may refuse without taking the others along. */
    static <BS> SuggestionProvider<BS> suggestionsOf(List<? extends CommandNode<BS>> nodes) {
        return (context, builder) -> {
            CompletableFuture<Suggestions> all = Suggestions.empty();
            for (CommandNode<BS> node : nodes) {
                if (!node.canUse(context.getSource())) {
                    continue;
                }
                CompletableFuture<Suggestions> own;
                try {
                    own = node.listSuggestions(context, builder.restart());
                } catch (CommandSyntaxException ignored) {
                    continue;
                }
                all = all.thenCombine(own, (left, right) -> Suggestions.merge(builder.getInput(), List.of(left, right)));
            }
            return all;
        };
    }

    private static <BS, T> ArgumentBuilder<BS, ?> argumentBuilder(
            ArgumentCommandNode<BS, T> node,
            String name,
            SuggestionProvider<BS> suggestions
    ) {
        return RequiredArgumentBuilder.<BS, T>argument(name, node.getType()).suggests(suggestions);
    }

    private CommandNode<BS> copy(
            CommandNode<BS> node,
            Predicate<BS> requirement,
            Collection<CommandNode<BS>> children,
            Set<ScopePosition<S>> continuing
    ) {
        return copy(node, builderLike(node, node.getName()), requirement, children, continuing);
    }

    private CommandNode<BS> copy(
            CommandNode<BS> node,
            ArgumentBuilder<BS, ?> builder,
            Predicate<BS> requirement,
            Collection<CommandNode<BS>> children,
            Set<ScopePosition<S>> continuing
    ) {
        builder.requires(requirement);
        builder.executes(node.getCommand());
        link(builder, children);
        CommandNode<BS> copy = builder.build();
        continueAfter(copy, continuing);
        return copy;
    }

    private Set<ScopePosition<S>> positionsAfter(CommandNode<BS> node) {
        return positions.getOrDefault(node, Set.of());
    }

    static Set<String> namesOf(Collection<? extends CommandNode<?>> nodes) {
        return nodes.stream().map(CommandNode::getName).collect(Collectors.toSet());
    }

    /** {@code name}, or the first of {@code name_2}, {@code name_3} and so on that is not taken. */
    static String firstFree(String name, Predicate<String> isTaken) {
        String candidate = name;
        for (int i = 2; isTaken.test(candidate); i++) {
            candidate = name + "_" + i;
        }
        return candidate;
    }
}
