package studio.mevera.imperat;

import net.minestom.server.command.builder.arguments.Argument;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.command.builder.arguments.ArgumentWord;
import net.minestom.server.command.builder.suggestion.SuggestionCallback;
import studio.mevera.imperat.util.Patterns;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * The native arguments of a command, arranged like in the tree that the client gets. Pathways that begin with the same
 * arguments share them.
 *
 * <p>Minestom and the client tell the nodes of that tree apart by name. So an argument gets a number if its name is taken
 * by a node before it, which Minestom cannot run, or by a different one beside it, which the client would drop.</p>
 */
final class SyntaxTree {

    private static final String FLAGS = "flags";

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

        private final Map<Key, Node> nodes = new HashMap<>();
        private final Set<String> before;
        private final Set<String> names;
        private boolean asksServer;

        private Position(Set<String> before, Set<String> names) {
            this.before = before;
            this.names = new HashSet<>(names);
        }
    }

    /** Arguments of one position that are the same node. */
    private record Key(String name, Type type, boolean greedy) {

    }

    private record Node(Argument<?> argument, Position next) {

    }

    /**
     * Returns the syntax of a pathway, followed by those that end with its flags. Flags may stand at any position behind the
     * name of the command, and the client only completes words for which there is a node.
     */
    List<Argument<?>[]> add(List<? extends studio.mevera.imperat.command.arguments.Argument<?>> parameters, boolean hasFlags) {
        int commandEnd = 0;
        for (int i = 0; i < parameters.size(); i++) {
            if (parameters.get(i).isCommand()) {
                commandEnd = i + 1;
            }
        }

        List<Argument<?>[]> syntaxes = new ArrayList<>();
        List<Argument<?>> syntax = new ArrayList<>();
        Position position = start;
        for (int i = 0; i <= parameters.size(); i++) {
            var parameter = i < parameters.size() ? parameters.get(i) : null;
            Node node = parameter == null ? null : place(position, parameter);
            if (hasFlags && i >= commandEnd && (parameter == null || !parameter.isGreedy())) {
                syntaxes.add(syntaxWithFlags(syntax, position));
            }
            if (node == null) {
                break;
            }
            syntax.add(node.argument());
            position = node.next();
            if (parameter.isGreedy()) {
                // Greedy text takes the flags in front of it and behind it as well.
                break;
            }
        }
        if (!syntax.isEmpty()) {
            syntaxes.addFirst(syntax.toArray(new Argument[0]));
        }
        return syntaxes;
    }

    private Argument<?>[] syntaxWithFlags(List<Argument<?>> before, Position position) {
        // Minestom must not take the words of another pathway for flags. The client does not know the filter.
        Node flags = place(position, new Key(FLAGS, null, true), true,
                name -> ArgumentType.StringArray(name).filter(words -> words.length > 0 && Patterns.isInputFlag(words[0])));
        List<Argument<?>> syntax = new ArrayList<>(before);
        syntax.add(flags.argument());
        return syntax.toArray(new Argument[0]);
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
        // The client cancels its question for one argument as soon as it asks for the next, and then shows nothing.
        if (!position.asksServer && node.argument() instanceof ArgumentDecorator<?> argument
                    && (hasCompletions || ArgumentDecorator.needsServer(argument))) {
            argument.askServer();
            position.asksServer = true;
        }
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
}
