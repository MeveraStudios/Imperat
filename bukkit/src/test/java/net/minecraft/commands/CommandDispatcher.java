package net.minecraft.commands;

import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import net.minecraft.commands.arguments.ArgumentScoreholder;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerCommandSendEvent;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/** Spigot's holder of a Brigadier dispatcher, which also builds the tree a player receives. */
public final class CommandDispatcher {

    private final com.mojang.brigadier.CommandDispatcher<CommandListenerWrapper> brigadier = new com.mojang.brigadier.CommandDispatcher<>();

    public com.mojang.brigadier.CommandDispatcher<CommandListenerWrapper> getBrigadier() {
        return brigadier;
    }

    /** What the server does with a clicked sign: it does not go through the command map. */
    public int run(CommandListenerWrapper source, String line) throws CommandSyntaxException {
        return brigadier.execute(new StringReader(line), source);
    }

    /**
     * The answer to a client that asks for completions.
     *
     * @throws IllegalStateException when the answer depends on the version: Spigot 1.18 leaves out the nodes that the
     *                               player may not use, and earlier versions ask every node
     */
    public CompletableFuture<Suggestions> complete(CommandListenerWrapper source, String line) {
        var parsed = brigadier.parse(line, source);
        Suggestions answer = brigadier.getCompletionSuggestions(parsed).join();
        Suggestions answerOf118 = completeWithUsableNodes(parsed, line);
        if (!answer.getList().equals(answerOf118.getList())) {
            throw new IllegalStateException("\"" + line + "\" gives " + answerOf118 + " on 1.18, and " + answer + " on earlier versions");
        }
        return CompletableFuture.completedFuture(answer);
    }

    private static Suggestions completeWithUsableNodes(ParseResults<CommandListenerWrapper> parsed, String line) {
        var context = parsed.getContext();
        var position = context.findSuggestionContext(line.length());
        var answers = new ArrayList<Suggestions>();
        for (var node : position.parent.getChildren()) {
            if (node.canUse(context.getSource())) {
                try {
                    answers.add(node.listSuggestions(context.build(line), new SuggestionsBuilder(line, position.startPos)).join());
                } catch (CommandSyntaxException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        return Suggestions.merge(line, answers);
    }

    /**
     * What {@code player} receives, built the way the server does it: every way to a node gets a node of its own,
     * and a redirect to a node that comes later is lost.
     *
     * @param askServer what the client does for an argument that has suggestions on the server
     * @throws IllegalStateException when the client could not read the packet and would disconnect
     */
    public RootCommandNode<CommandListenerWrapper> treeFor(Player player, SuggestionProvider<CommandListenerWrapper> askServer) {
        var tree = new RootCommandNode<CommandListenerWrapper>();
        var sent = new IdentityHashMap<CommandNode<CommandListenerWrapper>, CommandNode<CommandListenerWrapper>>();
        sent.put(brigadier.getRoot(), tree);
        send(brigadier.getRoot(), tree, new CommandListenerWrapper(player), askServer, sent);

        var event = new PlayerCommandSendEvent(player, tree.getChildren().stream().map(CommandNode::getName).collect(Collectors.toSet()));
        player.getServer().getPluginManager().callEvent(event);
        var visible = new RootCommandNode<CommandListenerWrapper>();
        tree.getChildren().stream().filter(node -> event.getCommands().contains(node.getName())).forEach(visible::addChild);

        requireKnownTypes(visible);
        return visible;
    }

    private static void send(
            CommandNode<CommandListenerWrapper> from,
            CommandNode<CommandListenerWrapper> to,
            CommandListenerWrapper source,
            SuggestionProvider<CommandListenerWrapper> askServer,
            Map<CommandNode<CommandListenerWrapper>, CommandNode<CommandListenerWrapper>> sent
    ) {
        // Up to 1.17.1 Brigadier itself keeps the children sorted.
        for (var node : from.getChildren().stream().sorted().toList()) {
            if (!node.canUse(source)) {
                continue;
            }
            ArgumentBuilder<CommandListenerWrapper, ?> builder =
                    node instanceof ArgumentCommandNode<CommandListenerWrapper, ?> argument && argument.getCustomSuggestions() != null
                            ? argument.createBuilder().suggests(askServer)
                            : node.createBuilder();
            builder.requires(client -> true);
            if (node.getRedirect() != null) {
                builder.redirect(sent.get(node.getRedirect()));
            }
            var copy = builder.build();
            sent.put(node, copy);
            to.addChild(copy);
            send(node, copy, source, askServer, sent);
        }
    }

    /** The server finds the serializer of a type by its class, and Imperat cannot add one. */
    private static void requireKnownTypes(CommandNode<?> node) {
        if (node instanceof ArgumentCommandNode<?, ?> argument) {
            Class<?> type = argument.getType().getClass();
            if (!type.getPackage().equals(ArgumentType.class.getPackage()) && !type.equals(ArgumentScoreholder.class)) {
                throw new IllegalStateException("Could not serialize " + argument.getType() + " of <" + node.getName() + ">");
            }
        }
        node.getChildren().forEach(CommandDispatcher::requireKnownTypes);
    }
}
