package studio.mevera.imperat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A client that got {@code commands} from a proxy. It completes literals itself and asks the proxy for arguments.
 *
 * <p>It reads lines with the Brigadier of Velocity, which differs in one thing: where a literal fits, that one also tries the
 * arguments beside it. So it can lose its way behind such a literal if the next word has a character like {@code =}.</p>
 */
record FakeClient(FakeProxy proxy, Player player, RootCommandNode<CommandSource> commands) {

    List<String> names() {
        return namesOf(commands.getChildren());
    }

    /** The names of the nodes behind the one that {@code path} leads to, by the names of the nodes on the way. */
    List<String> after(String... path) {
        CommandNode<CommandSource> node = commands;
        for (String name : path) {
            node = node.getChild(name);
        }
        return namesOf(node.getChildren());
    }

    private static List<String> namesOf(Collection<CommandNode<CommandSource>> nodes) {
        return nodes.stream().map(CommandNode::getName).toList();
    }

    Collection<CommandNode<CommandSource>> allNodes() {
        Set<CommandNode<CommandSource>> found = Collections.newSetFromMap(new IdentityHashMap<>());
        List<CommandNode<CommandSource>> open = new ArrayList<>(List.of(commands));
        while (!open.isEmpty()) {
            CommandNode<CommandSource> node = open.remove(open.size() - 1);
            if (found.add(node)) {
                open.addAll(node.getChildren());
                if (node.getRedirect() != null) {
                    open.add(node.getRedirect());
                }
            }
        }
        return found;
    }

    List<ArgumentType<?>> argumentTypes() {
        List<ArgumentType<?>> types = new ArrayList<>();
        for (CommandNode<CommandSource> node : allNodes()) {
            if (node instanceof ArgumentCommandNode<CommandSource, ?> argument) {
                types.add(argument.getType());
            }
        }
        return types;
    }

    static List<CommandNode<CommandSource>> askingAfter(CommandNode<CommandSource> node) {
        return node.getChildren().stream()
                       .filter(child -> child instanceof ArgumentCommandNode<?, ?> argument && argument.getCustomSuggestions() != null)
                       .toList();
    }

    /** The names of the nodes that color {@code line}, or an error if the client would mark some of it as wrong. */
    List<String> colors(String line) {
        ParseResults<CommandSource> parsed = parse(line);
        if (parsed.getReader().canRead()) {
            throw new AssertionError("red from '" + parsed.getReader().getRemaining() + "' in '" + line + "'");
        }
        List<String> names = new ArrayList<>();
        for (CommandContextBuilder<CommandSource> context = parsed.getContext(); context != null; context = context.getChild()) {
            for (ParsedCommandNode<CommandSource> node : context.getNodes()) {
                names.add(node.getNode().getName());
            }
        }
        return names;
    }

    /** What the player sees while typing. Nothing, if the client needs more than one answer for that. */
    Set<String> complete(String line) {
        CommandNode<CommandSource> parent = parse(line).getContext().findSuggestionContext(line.length()).parent;
        int start = parse(line).getContext().findSuggestionContext(line.length()).startPos;
        List<CommandNode<CommandSource>> asking = askingAfter(parent);
        if (asking.size() > 1) {
            return Set.of();
        }
        Set<String> completions = new LinkedHashSet<>();
        parent.getChildren().stream()
                .filter(child -> !(child instanceof ArgumentCommandNode) && child.getName().startsWith(line.substring(start)))
                .forEach(child -> completions.add(child.getName()));
        if (!asking.isEmpty()) {
            proxy.suggestions(player, line).getList().stream().map(Suggestion::getText).forEach(completions::add);
        }
        return completions;
    }

    private ParseResults<CommandSource> parse(String line) {
        return new CommandDispatcher<>(commands).parse(line, player);
    }
}
