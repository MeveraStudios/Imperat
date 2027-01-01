package studio.mevera.imperat;

import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.CommandExecutor;
import net.minestom.server.command.builder.arguments.Argument;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.command.builder.arguments.ArgumentWord;
import net.minestom.server.command.builder.condition.CommandCondition;
import net.minestom.server.command.builder.suggestion.SuggestionCallback;
import studio.mevera.imperat.permissions.PermissionHolder;
import studio.mevera.imperat.util.Patterns;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * The native arguments of a command, arranged like in the tree that the client gets. Pathways that begin with the same
 * arguments share them. A player sees an argument if he may use at least one of the pathways that it belongs to.
 *
 * <p>Minestom and the client tell the nodes of that tree apart by name. So an argument gets a number if its name is taken
 * by a node before it, which Minestom cannot run, or by a different one beside it, which the client would drop.</p>
 */
final class SyntaxTree {

    private static final String FLAGS = "flags";
    private static final String QUESTION = "argument";

    private final MinestomImperat<?> imperat;
    private final SuggestionCallback completions;
    private final Position start;

    /**
     * @param path        the names of the subcommands up to this command
     * @param subcommands the names that may follow it
     */
    SyntaxTree(MinestomImperat<?> imperat, Set<String> path, Set<String> subcommands) {
        this.imperat = imperat;
        this.completions = SyntaxDataLoader.loadCompletions(imperat);
        this.start = new Position(path, subcommands);
    }

    /** What may follow the same words. */
    private static final class Position {

        private final Map<Key, Node> nodes = new LinkedHashMap<>();
        private final Set<String> before;
        private final Set<String> names;

        private Position(Set<String> before, Set<String> names) {
            this.before = before;
            this.names = new HashSet<>(names);
        }
    }

    /** Arguments of one position that are the same node. */
    private record Key(String name, Type type, boolean greedy) {

    }

    private static final class Node {

        private final Argument<?> argument;
        private final Position next;
        private final List<Access> pathways = new ArrayList<>();
        private boolean needsServer;
        private boolean endsPathway;

        private Node(Argument<?> argument, Position next) {
            this.argument = argument;
            this.next = next;
        }

        /** Whether everybody who sees one of {@code others} also sees this node, as far as their permissions tell. */
        private boolean isVisibleWith(List<Node> others) {
            var permissions = pathways.stream().map(Access::permissions).toList();
            return permissions.contains(Set.of()) || others.stream().flatMap(node -> node.pathways.stream())
                                                             .allMatch(access -> permissions.contains(access.permissions()));
        }
    }

    /** What a pathway asks for: the permissions of all of {@code holders}. */
    private record Access(List<PermissionHolder> holders) {

        private Set<String> permissions() {
            Set<String> permissions = new HashSet<>();
            for (PermissionHolder holder : holders) {
                if (!holder.getPermissionsData().isEmpty()) {
                    permissions.add(holder.getPermissionsData().getCondition().toString());
                }
            }
            return permissions;
        }
    }

    /**
     * Adds a pathway, with a node for its flags at every position where they may stand. That is any position behind the name of
     * the command, and the client only completes words for which there is a node.
     *
     * @param holders whose permissions the pathway needs
     */
    void add(
            List<PermissionHolder> holders, List<? extends studio.mevera.imperat.command.arguments.Argument<?>> parameters, boolean hasFlags
    ) {
        int commandEnd = 0;
        for (int i = 0; i < parameters.size(); i++) {
            if (parameters.get(i).isCommand()) {
                commandEnd = i + 1;
            }
        }

        Access access = new Access(holders);
        Node last = null;
        Position position = start;
        for (int i = 0; i <= parameters.size(); i++) {
            var parameter = i < parameters.size() ? parameters.get(i) : null;
            Node node = parameter == null ? null : place(position, parameter);
            if (hasFlags && i >= commandEnd && (parameter == null || !parameter.isGreedy())) {
                placeFlags(position).pathways.add(access);
            }
            if (node == null) {
                break;
            }
            node.pathways.add(access);
            last = node;
            position = node.next;
            if (parameter.isGreedy()) {
                // Greedy text takes the flags in front of it and behind it as well.
                break;
            }
        }
        if (last != null) {
            last.endsPathway = true;
        }
    }

    private Node placeFlags(Position position) {
        // Minestom must not take the words of another pathway for flags. The client does not know the filter.
        Node flags = place(position, new Key(FLAGS, null, true), true,
                name -> ArgumentType.StringArray(name).filter(words -> words.length > 0 && Patterns.isInputFlag(words[0])));
        flags.endsPathway = true;
        return flags;
    }

    private Node place(Position position, studio.mevera.imperat.command.arguments.Argument<?> parameter) {
        boolean hasCompletions = parameter.getSuggestionResolver() != null || parameter.type().getSuggestionProvider() != null;
        Node node = place(position, new Key(parameter.getName(), parameter.valueType(), parameter.isGreedy()), hasCompletions,
                name -> SyntaxDataLoader.argFromParameter(parameter, name));
        if (parameter.isCommand()) {
            position.names.addAll(parameter.asCommand().aliases());
        }
        return node;
    }

    private Node place(Position position, Key key, boolean hasCompletions, Function<String, Argument<?>> loader) {
        Node node = position.nodes.computeIfAbsent(key, ignored -> {
            String name = key.name();
            for (int i = 2; position.before.contains(name) || position.names.contains(name); i++) {
                name = key.name() + "_" + i;
            }
            position.names.add(name);
            Set<String> path = new HashSet<>(position.before);
            path.add(name);
            return new Node(decorate(loader.apply(name)), new Position(path, Set.of()));
        });
        node.needsServer |= node.argument instanceof ArgumentDecorator<?> argument
                                    && (hasCompletions || ArgumentDecorator.needsServer(argument));
        return node;
    }

    private Argument<?> decorate(Argument<?> argument) {
        boolean isLiteral = argument instanceof ArgumentWord word && word.hasRestrictions();
        if (isLiteral || argument.parser() == null) {
            // Minestom recognizes literals, enums, groups and loops by their class when it builds the tree.
            return argument.setSuggestionCallback(completions);
        }
        return new ArgumentDecorator<>(argument, completions);
    }

    /** Gives {@code command} one syntax for each node that a pathway ends at. */
    void publish(Command command, CommandExecutor executor) {
        publish(start, List.of(), command, executor);
    }

    private void publish(Position position, List<Argument<?>> before, Command command, CommandExecutor executor) {
        letOneNodeAsk(position);
        for (Node node : position.nodes.values()) {
            List<Argument<?>> syntax = new ArrayList<>(before);
            syntax.add(node.argument);
            if (node.endsPathway) {
                command.addConditionalSyntax(visibility(node), executor, syntax.toArray(new Argument[0]));
            }
            publish(node.next, syntax, command, executor);
        }
    }

    /**
     * The client cancels its question for one argument as soon as it asks for the next, and then shows nothing. So only one of
     * them may ask, and everybody who sees one of the others has to see that one.
     */
    private void letOneNodeAsk(Position position) {
        List<Node> needServer = position.nodes.values().stream().filter(node -> node.needsServer).toList();
        if (needServer.isEmpty()) {
            return;
        }
        Node asking = needServer.stream().filter(node -> node.isVisibleWith(needServer)).findFirst()
                              .orElseGet(() -> placeQuestion(position, needServer));
        ((ArgumentDecorator<?>) asking.argument).askServer();
    }

    /** A node that only asks, for which the client does not need to accept a word: no number is between 1 and 0. */
    private Node placeQuestion(Position position, List<Node> needServer) {
        Node question = place(position, new Key(QUESTION, null, false), true, name -> ArgumentType.Integer(name).between(1, 0));
        needServer.forEach(node -> question.pathways.addAll(node.pathways));
        question.endsPathway = true;
        return question;
    }

    /**
     * Minestom asks without an input whether to show a node, and with one whether to run it. By then Imperat has to decide,
     * because only it knows which of the pathways the input belongs to, and it tells the player if he may not use that one.
     */
    private CommandCondition visibility(Node node) {
        List<List<CommandCondition>> pathways = node.pathways.stream()
                .map(access -> access.holders().stream().map(holder -> SyntaxDataLoader.loadCondition(imperat, holder)).toList())
                .toList();
        return (sender, input) -> input != null || pathways.stream().anyMatch(
                conditions -> conditions.stream().allMatch(condition -> condition.canUse(sender, null)));
    }
}
