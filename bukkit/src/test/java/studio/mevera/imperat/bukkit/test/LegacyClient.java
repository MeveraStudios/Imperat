package studio.mevera.imperat.bukkit.test;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The client of a player on a server before 1.20.5. It only knows what the command packet can carry: names, Brigadier's
 * own argument types, whether a node can be executed and whether the server completes it.
 */
final class LegacyClient {

    private final CommandNode<PlayerMock> serverRoot;
    private final PlayerMock player;
    private final boolean sortedByName;
    private final RootCommandNode<PlayerMock> root = new RootCommandNode<>();

    LegacyClient(CommandNode<PlayerMock> serverRoot, PlayerMock player) {
        this(serverRoot, player, false);
    }

    /**
     * @param sortedByName whether the server and the client have Brigadier 1.0.17, like Minecraft up to 1.16.5. That one
     *                     sorts the children of a node by name, while later versions keep the order they were added in.
     */
    LegacyClient(CommandNode<PlayerMock> serverRoot, PlayerMock player, boolean sortedByName) {
        this.serverRoot = serverRoot;
        this.player = player;
        this.sortedByName = sortedByName;
        var received = new IdentityHashMap<CommandNode<PlayerMock>, CommandNode<PlayerMock>>();
        received.put(serverRoot, root);
        receive(serverRoot, root, received);
    }

    /** {@code Commands#fillUsableCommands}, and the packet with its result. */
    private void receive(
            CommandNode<PlayerMock> sent,
            CommandNode<PlayerMock> result,
            Map<CommandNode<PlayerMock>, CommandNode<PlayerMock>> received
    ) {
        List<CommandNode<PlayerMock>> children = new ArrayList<>(sent.getChildren());
        if (sortedByName) {
            children.sort(null);
        }
        for (CommandNode<PlayerMock> child : children) {
            if (!child.canUse(player)) {
                continue;
            }
            ArgumentBuilder<PlayerMock, ?> builder = child instanceof ArgumentCommandNode<PlayerMock, ?> argument
                                                             ? readable(argument)
                                                             : LiteralArgumentBuilder.literal(child.getName());
            if (child.getCommand() != null) {
                builder.executes(context -> 1);
            }
            if (child.getRedirect() != null) {
                // A redirect only survives when its target has been copied before it.
                builder.redirect(received.get(child.getRedirect()));
            }
            CommandNode<PlayerMock> copy = builder.build();
            received.put(child, copy);
            result.addChild(copy);
            receive(child, copy, received);
        }
    }

    /** The packet has a number for each argument type of the game, and cannot be written with any other type. */
    private ArgumentBuilder<PlayerMock, ?> readable(ArgumentCommandNode<PlayerMock, ?> argument) {
        if (!(argument.getType() instanceof StringArgumentType type)) {
            throw new IllegalArgumentException("Unrecognized argument type " + argument.getType() + " at " + argument.getName());
        }
        var builder = RequiredArgumentBuilder.<PlayerMock, String>argument(argument.getName(), type);
        if (argument.getCustomSuggestions() != null) {
            builder.suggests((context, ignored) -> CompletableFuture.completedFuture(askServer(context.getInput())));
        }
        return builder;
    }

    /** The server's answer has one range for all completions. */
    private Suggestions askServer(String line) {
        Suggestions answer = suggestions(serverRoot, line);
        for (Suggestion suggestion : answer.getList()) {
            if (!suggestion.getRange().equals(answer.getRange())) {
                throw new AssertionError(suggestion + " does not have the range " + answer.getRange());
            }
        }
        return answer;
    }

    private Suggestions suggestions(CommandNode<PlayerMock> root, String line) {
        var dispatcher = new CommandDispatcher<>((RootCommandNode<PlayerMock>) root);
        return dispatcher.getCompletionSuggestions(parse(dispatcher, line)).join();
    }

    private ParseResults<PlayerMock> parse(CommandDispatcher<PlayerMock> dispatcher, String line) {
        StringReader reader = new StringReader(line);
        if (line.startsWith("/")) {
            reader.skip();
        }
        return dispatcher.parse(reader, player);
    }

    RootCommandNode<PlayerMock> root() {
        return root;
    }

    /** True when the line is not red, and pressing enter runs it. */
    boolean accepts(String line) {
        ParseResults<PlayerMock> parse = parse(new CommandDispatcher<>(root), line);
        return !parse.getReader().canRead() && parse.getContext().getLastChild().getCommand() != null;
    }

    /** The lines that the completions behind {@code line} lead to. */
    List<String> complete(String line) {
        return suggestions(root, line).getList().stream().map(suggestion -> suggestion.apply(line)).toList();
    }

    /** The names of the nodes behind {@code path}, which the client shows as usage. */
    List<String> usageAfter(String... path) {
        return new CommandDispatcher<>(root).findNode(List.of(path)).getChildren().stream().map(CommandNode::getName).toList();
    }
}
