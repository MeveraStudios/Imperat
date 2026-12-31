package studio.mevera.imperat;

import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import studio.mevera.imperat.command.tree.projection.ProjectedNode;
import studio.mevera.imperat.context.CommandSource;

import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Puts nodes below their parent without leaving name clashes to Brigadier.
 *
 * <p>Brigadier identifies siblings by name. Adding a second node of the same name changes the first
 * one: it adopts the children of the second and drops its type and requirement. That loses a
 * subcommand or an argument when the two have nothing in common, and since built nodes are shared
 * between parents, it can even make a node its own descendant. The linker never changes a built
 * node. It joins overloads of one argument or subcommand in a new node, and renames an argument
 * that only happens to share its name with something else.</p>
 *
 * <p>It also remembers which scopes continue after each node, through every copy it makes.</p>
 */
final class NodeLinker<S extends CommandSource, BS> {

    private final Map<CommandNode<BS>, Set<ProjectedNode<S>>> scopes = new IdentityHashMap<>();
    /** Joined nodes by their two origins, so that parents keep sharing the result. */
    private final Map<CommandNode<BS>, Map<CommandNode<BS>, CommandNode<BS>>> joined = new IdentityHashMap<>();

    /** Every node after which the arguments, subcommands and flags of some scopes may be typed. */
    Map<CommandNode<BS>, Set<ProjectedNode<S>>> scopes() {
        return scopes;
    }

    void continueAfter(CommandNode<BS> node, Collection<ProjectedNode<S>> continuing) {
        if (!continuing.isEmpty()) {
            scopes.computeIfAbsent(node, ignored -> new LinkedHashSet<>()).addAll(continuing);
        }
    }

    /** Adds {@code children}, in order, to {@code parent}, which must not have any yet. */
    void link(ArgumentBuilder<BS, ?> parent, Collection<CommandNode<BS>> children) {
        Set<String> literals = namesOf(children.stream().filter(LiteralCommandNode.class::isInstance).toList());
        Map<String, CommandNode<BS>> byName = new LinkedHashMap<>();
        for (CommandNode<BS> child : children) {
            // The player types the name of a literal, so the argument has to give way.
            CommandNode<BS> named = child instanceof LiteralCommandNode || !literals.contains(child.getName())
                                            ? child
                                            : renamed(child, firstFree(child.getName(), namesOf(children)));
            byName.merge(named.getName(), named, this::join);
        }
        byName.values().forEach(parent::then);
    }

    CommandNode<BS> renamed(CommandNode<BS> node, String name) {
        return copy(node, name, node.getRequirement(), node.getChildren(), scopesAfter(node));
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
        List<CommandNode<BS>> children = new ArrayList<>(first.getChildren());
        children.addAll(second.getChildren());
        Set<ProjectedNode<S>> continuing = new LinkedHashSet<>(scopesAfter(first));
        continuing.addAll(scopesAfter(second));

        CommandNode<BS> result = copy(
                first, first.getName(), first.getRequirement().or(second.getRequirement()), children, continuing
        );
        joinedWithFirst.put(second, result);
        return result;
    }

    private CommandNode<BS> copy(
            CommandNode<BS> node,
            String name,
            Predicate<BS> requirement,
            Collection<CommandNode<BS>> children,
            Set<ProjectedNode<S>> continuing
    ) {
        ArgumentBuilder<BS, ?> builder = node instanceof ArgumentCommandNode<BS, ?> argument
                                                 ? argumentBuilder(argument, name)
                                                 : LiteralArgumentBuilder.literal(name);
        builder.requires(requirement);
        builder.executes(node.getCommand());
        link(builder, children);
        CommandNode<BS> copy = builder.build();
        continueAfter(copy, continuing);
        return copy;
    }

    private static <BS, T> ArgumentBuilder<BS, ?> argumentBuilder(ArgumentCommandNode<BS, T> node, String name) {
        return RequiredArgumentBuilder.<BS, T>argument(name, node.getType()).suggests(node.getCustomSuggestions());
    }

    private Set<ProjectedNode<S>> scopesAfter(CommandNode<BS> node) {
        return scopes.getOrDefault(node, Set.of());
    }

    static Set<String> namesOf(Collection<? extends CommandNode<?>> nodes) {
        return nodes.stream().map(CommandNode::getName).collect(Collectors.toSet());
    }

    /** {@code name}, or the first of {@code name_2}, {@code name_3} and so on that is not taken. */
    static String firstFree(String name, Set<String> taken) {
        String candidate = name;
        for (int i = 2; taken.contains(candidate); i++) {
            candidate = name + "_" + i;
        }
        return candidate;
    }
}
