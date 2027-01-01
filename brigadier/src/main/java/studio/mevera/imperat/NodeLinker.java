package studio.mevera.imperat;

import com.mojang.brigadier.arguments.ArgumentType;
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
import studio.mevera.imperat.context.CommandSource;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.stream.Collectors;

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
 * <p>It also remembers which scopes continue after each node and which nodes take text, through every copy it makes.</p>
 */
final class NodeLinker<S extends CommandSource, BS> {

    private final ArgumentType<?> anyWord;
    private final Map<CommandNode<BS>, Set<ScopePosition<S>>> positions = new IdentityHashMap<>();
    /** The types of the arguments that take text, which a player may put in quotes. */
    private final Set<ArgumentType<?>> texts = Collections.newSetFromMap(new IdentityHashMap<>());
    /** Joined nodes by their two origins, so that parents keep sharing the result. */
    private final Map<CommandNode<BS>, Map<CommandNode<BS>, CommandNode<BS>>> joined = new IdentityHashMap<>();

    /** @param anyWord what the platform uses for an argument that takes a word of any kind */
    NodeLinker(ArgumentType<?> anyWord) {
        this.anyWord = anyWord;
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

    void markAsText(ArgumentType<?> type) {
        texts.add(type);
    }

    /** Whether {@code type} is that of an argument for text, or of one joined with such an argument. */
    boolean takesText(ArgumentType<?> type) {
        return texts.contains(type);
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
        linked.values().forEach(parent::then);
    }

    CommandNode<BS> renamed(CommandNode<BS> node, String name) {
        if (name.equals(node.getName())) {
            return node;
        }
        ArgumentBuilder<BS, ?> builder = node instanceof ArgumentCommandNode<BS, ?> argument
                                                 ? argumentBuilder(argument, name, argument.getCustomSuggestions())
                                                 : LiteralArgumentBuilder.literal(name);
        return copy(node, builder, node.getRequirement(), node.getChildren(), positionsAfter(node));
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
        if (first instanceof ArgumentCommandNode<BS, ?> argument && second instanceof ArgumentCommandNode<BS, ?> other
                    && takesText(other.getType())) {
            markAsText(argument.getType());
        }
        List<CommandNode<BS>> children = new ArrayList<>(first.getChildren());
        children.addAll(second.getChildren());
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
