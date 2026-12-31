package studio.mevera.imperat.backend.capability.impl;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Rewrites the tree of a command into the one that Spigot sends to its players.
 *
 * <p>The players' clients only need the tree to show what a command looks like, and to know where they have to ask the
 * server for completions. Two things keep it small:</p>
 * <ul>
 *   <li>A client waits for one answer of the server at a time. If two arguments may follow in the same place, it asks
 *   twice, forgets the first question, and shows nothing at all. So at most one argument follows, whatever the player
 *   may use. The server completes the whole line, so one question is enough.</li>
 *   <li>Spigot builds a node for every way that leads to it, on the main thread for each player who joins. So a line
 *   has one way through the tree. What may also be typed in between, such as flags, takes the place of an argument, and
 *   the last argument takes the rest of the line.</li>
 * </ul>
 */
final class ClientCommandTree<BS> {

    /** A node of the original tree, and who may get there. */
    private record Step<BS>(CommandNode<BS> node, Predicate<BS> allowed) {
    }

    private final ArgumentType<?> anyWord;
    private final ArgumentType<?> flag;

    /**
     * @param anyWord the type for an argument that is followed by others
     * @param flag    the type that marks the flags in the original tree
     */
    ClientCommandTree(ArgumentType<?> anyWord, ArgumentType<?> flag) {
        this.anyWord = anyWord;
        this.flag = flag;
    }

    LiteralCommandNode<BS> describe(LiteralCommandNode<BS> command) {
        LiteralArgumentBuilder<BS> builder = LiteralArgumentBuilder.<BS>literal(command.getName()).requires(command.getRequirement());
        nodesAfter(List.of(new Step<>(command, command.getRequirement())), Set.of()).forEach(builder::then);
        return builder.build();
    }

    /**
     * @param steps       the nodes of the original tree that the last word may stand for
     * @param subcommands those that could be typed earlier, and that the original tree repeats behind optional arguments
     */
    private List<CommandNode<BS>> nodesAfter(List<Step<BS>> steps, Set<CommandNode<BS>> subcommands) {
        Map<String, List<Step<BS>>> literals = new LinkedHashMap<>();
        List<Step<BS>> arguments = new ArrayList<>();
        List<Step<BS>> flags = new ArrayList<>();
        List<Step<BS>> repeated = new ArrayList<>();
        Set<CommandNode<BS>> known = Collections.newSetFromMap(new IdentityHashMap<>());
        known.addAll(subcommands);
        for (Step<BS> step : steps) {
            for (CommandNode<BS> child : step.node().getChildren()) {
                // Whoever sees the only step there is may take it.
                Step<BS> next = new Step<>(child, steps.size() == 1 ? child.getRequirement() : step.allowed().and(child.getRequirement()));
                if (typeOf(child) == flag) {
                    add(next, flags);
                } else if (!(child instanceof LiteralCommandNode)) {
                    add(next, arguments);
                } else if (subcommands.contains(child)) {
                    add(next, repeated);
                } else {
                    add(next, literals.computeIfAbsent(child.getName(), name -> new ArrayList<>()));
                    known.add(child);
                }
            }
        }

        List<CommandNode<BS>> nodes = new ArrayList<>();
        literals.forEach((name, meanings) ->
                nodes.add(build(LiteralArgumentBuilder.literal(name), anyOf(meanings), nodesAfter(meanings, Set.of()))));
        addArgument(nodes, arguments, flags, repeated, known);
        return nodes;
    }

    /** A shared node can be reached in several ways. It is still a single step. */
    private static <BS> void add(Step<BS> step, List<Step<BS>> steps) {
        for (int i = 0; i < steps.size(); i++) {
            Step<BS> known = steps.get(i);
            if (known.node() == step.node()) {
                steps.set(i, new Step<>(step.node(), known.allowed().or(step.allowed())));
                return;
            }
        }
        steps.add(step);
    }

    /** Adds the node of the next argument, in a version for everyone: only the first one a player may use is sent to him. */
    private void addArgument(
            List<CommandNode<BS>> nodes,
            List<Step<BS>> arguments,
            List<Step<BS>> flags,
            List<Step<BS>> repeated,
            Set<CommandNode<BS>> subcommands
    ) {
        Map<String, Predicate<BS>> byName = new LinkedHashMap<>();
        arguments.forEach(argument -> byName.merge(argument.node().getName(), argument.allowed(), Predicate::or));
        Map<String, Predicate<BS>> versions = new LinkedHashMap<>();
        if (byName.size() > 1) {
            versions.put(String.join("|", byName.keySet()), byName.values().stream().reduce(Predicate::and).orElseThrow());
        }
        versions.putAll(byName);

        boolean takesTheRest = arguments.stream().anyMatch(argument -> isGreedy(argument.node()));
        List<CommandNode<BS>> next = takesTheRest || arguments.isEmpty() ? List.of() : nodesAfter(arguments, subcommands);
        ArgumentType<?> type = next.isEmpty() ? StringArgumentType.greedyString() : anyWord;

        Predicate<BS> sent = source -> false;
        for (Map.Entry<String, Predicate<BS>> version : versions.entrySet()) {
            nodes.add(build(argument(freeName(version.getKey(), nodes), type), version.getValue().and(sent.negate()), next));
            sent = sent.or(version.getValue());
        }

        List<Step<BS>> others = new ArrayList<>(flags);
        others.addAll(repeated);
        if (!others.isEmpty()) {
            String name = freeName(flags.isEmpty() ? "args" : "flags", nodes);
            nodes.add(build(argument(name, StringArgumentType.greedyString()), anyOf(others).and(sent.negate()), List.of()));
        }
    }

    private static <BS> RequiredArgumentBuilder<BS, ?> argument(String name, ArgumentType<?> type) {
        return RequiredArgumentBuilder.argument(name, type);
    }

    private static <BS> CommandNode<BS> build(ArgumentBuilder<BS, ?> builder, Predicate<BS> allowed, List<CommandNode<BS>> next) {
        builder.requires(allowed);
        next.forEach(builder::then);
        return builder.build();
    }

    private static <BS> Predicate<BS> anyOf(List<Step<BS>> steps) {
        return steps.stream().map(Step::allowed).reduce(Predicate::or).orElseThrow();
    }

    private static ArgumentType<?> typeOf(CommandNode<?> node) {
        return node instanceof ArgumentCommandNode<?, ?> argument ? argument.getType() : null;
    }

    private static boolean isGreedy(CommandNode<?> node) {
        return typeOf(node) instanceof StringArgumentType string && string.getType() == StringArgumentType.StringType.GREEDY_PHRASE;
    }

    private static <BS> String freeName(String name, List<CommandNode<BS>> siblings) {
        String candidate = name;
        for (int i = 2; isTaken(candidate, siblings); i++) {
            candidate = name + "_" + i;
        }
        return candidate;
    }

    private static <BS> boolean isTaken(String name, List<CommandNode<BS>> siblings) {
        return siblings.stream().anyMatch(sibling -> sibling.getName().equals(name));
    }
}
