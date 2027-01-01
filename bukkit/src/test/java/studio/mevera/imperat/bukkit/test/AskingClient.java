package studio.mevera.imperat.bukkit.test;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * A player who completes a line. The client asks for every argument with suggestions that may follow, and waits for all
 * the answers before it shows any. But it only has room for one question ({@code ClientSuggestionProvider}): the next one
 * cancels the one before, and then nothing is shown.
 */
final class AskingClient {

    private final PlayerMock player;
    private final CommandDispatcher<PlayerMock> server = new CommandDispatcher<>();
    private final CommandDispatcher<PlayerMock> client;
    private final int room;
    /** The questions that are still waiting for an answer, the latest one last. */
    private final Deque<CompletableFuture<Suggestions>> pending = new ArrayDeque<>();
    private int questions;

    /** @param completions what the client shows, or {@code null} if the answer never gets that far */
    record Window(List<String> completions, int questions) {
    }

    /** @param ids how the server finds a node again that it has written already */
    private AskingClient(
            PlayerMock player,
            RootCommandNode<PlayerMock> serverTree,
            RootCommandNode<PlayerMock> sent,
            Map<CommandNode<PlayerMock>, Integer> ids,
            int room
    ) {
        this.player = player;
        this.room = room;
        serverTree.getChildren().forEach(server.getRoot()::addChild);
        this.client = new CommandDispatcher<>(new Packet(sent, ids).read());
    }

    /** A client of Minecraft 1.20.6 to 26.3. Each argument has a type of its own there, but the server joins equal nodes. */
    static AskingClient of(PlayerMock player, RootCommandNode<PlayerMock> serverTree) {
        return new AskingClient(player, serverTree, PaperTreeModel.sentTo(player, serverTree, true), new HashMap<>(), 1);
    }

    /** A client of Minecraft 26.4. Types that are the same for it are equal there, but the server sends every node. */
    static AskingClient since26_4(PlayerMock player, RootCommandNode<PlayerMock> serverTree) {
        var sent = PaperTreeModel.sentTo(player, EqualTypes.copyOf(serverTree), true);
        return new AskingClient(player, serverTree, sent, new IdentityHashMap<>(), 1);
    }

    /** A client that could wait for any number of answers. There is none like that. */
    static AskingClient withRoomForAll(PlayerMock player, RootCommandNode<PlayerMock> serverTree) {
        return new AskingClient(player, serverTree, PaperTreeModel.sentTo(player, serverTree, true), new HashMap<>(), Integer.MAX_VALUE);
    }

    Window complete(String line) {
        pending.clear();
        questions = 0;
        var shown = client.getCompletionSuggestions(client.parse(line, player));
        if (!pending.isEmpty()) {
            Suggestions answer = answer(line).join();
            pending.forEach(question -> question.complete(answer));
        }
        return new Window(shown.isDone() && !shown.isCompletedExceptionally() ? textsOf(shown.join()) : null, questions);
    }

    /** What the server answers to somebody who types {@code line}. */
    List<String> answerOfServer(String line) {
        return textsOf(answer(line).join());
    }

    private CompletableFuture<Suggestions> answer(String line) {
        return server.getCompletionSuggestions(server.parse(line, player));
    }

    private static List<String> textsOf(Suggestions suggestions) {
        return suggestions.getList().stream().map(Suggestion::getText).toList();
    }

    private CompletableFuture<Suggestions> ask() {
        questions++;
        if (pending.size() == room) {
            pending.remove().cancel(false);
        }
        pending.add(new CompletableFuture<>());
        return pending.getLast();
    }

    /** The positions with more than one question, by the name of the node before them. */
    List<String> positionsWithSeveralQuestions() {
        List<String> names = new ArrayList<>();
        addPositionsWithSeveralQuestions(client.getRoot(), Collections.newSetFromMap(new IdentityHashMap<>()), names);
        return names;
    }

    private static void addPositionsWithSeveralQuestions(
            CommandNode<PlayerMock> node, Set<CommandNode<PlayerMock>> checked, List<String> names
    ) {
        if (!checked.add(node)) {
            return;
        }
        if (node.getChildren().stream().filter(AskingClient::asks).count() > 1) {
            names.add(node.getName());
        }
        node.getChildren().forEach(child -> addPositionsWithSeveralQuestions(child, checked, names));
    }

    /** Whether the client has to ask the server to complete this node. */
    static boolean asks(CommandNode<PlayerMock> node) {
        return node instanceof ArgumentCommandNode<PlayerMock, ?> argument && argument.getCustomSuggestions() != null;
    }

    /**
     * {@code ClientboundCommandsPacket}: the server writes each node once. Up to Minecraft 26.3 it finds it again by equality,
     * which includes neither the suggestions nor the redirect, and since 26.4 by identity ({@code Reference2IntOpenHashMap}).
     */
    private final class Packet {

        private final Map<CommandNode<PlayerMock>, Integer> ids;
        private final List<CommandNode<PlayerMock>> written = new ArrayList<>();
        private final List<CommandNode<PlayerMock>> read;

        private Packet(RootCommandNode<PlayerMock> root, Map<CommandNode<PlayerMock>, Integer> ids) {
            this.ids = ids;
            List<CommandNode<PlayerMock>> queue = new ArrayList<>(List.of(root));
            for (int next = 0; next < queue.size(); next++) {
                CommandNode<PlayerMock> node = queue.get(next);
                if (ids.putIfAbsent(node, written.size()) == null) {
                    written.add(node);
                    queue.addAll(node.getChildren());
                    if (node.getRedirect() != null) {
                        queue.add(node.getRedirect());
                    }
                }
            }
            this.read = new ArrayList<>(Collections.nCopies(written.size(), null));
        }

        private RootCommandNode<PlayerMock> read() {
            return (RootCommandNode<PlayerMock>) read(0);
        }

        private CommandNode<PlayerMock> read(int id) {
            if (read.get(id) != null) {
                return read.get(id);
            }
            CommandNode<PlayerMock> original = written.get(id);
            CommandNode<PlayerMock> node;
            if (original instanceof RootCommandNode) {
                node = new RootCommandNode<>();
            } else {
                ArgumentBuilder<PlayerMock, ?> builder;
                if (original instanceof ArgumentCommandNode<PlayerMock, ?> argument) {
                    builder = RequiredArgumentBuilder.argument(argument.getName(), argument.getType());
                    if (argument.getCustomSuggestions() != null) {
                        ((RequiredArgumentBuilder<PlayerMock, ?>) builder).suggests((context, suggestions) -> ask());
                    }
                } else {
                    builder = LiteralArgumentBuilder.literal(original.getName());
                }
                if (original.getRedirect() != null) {
                    builder.redirect(read(ids.get(original.getRedirect())));
                }
                node = builder.executes(original.getCommand()).build();
            }
            read.set(id, node);
            original.getChildren().forEach(child -> node.addChild(read(ids.get(child))));
            return node;
        }
    }

    /** What changed since 26.3. {@code SerializableArgumentMapper}: the same kind of string is the same type everywhere. */
    private static final class EqualTypes {

        private final Map<StringArgumentType.StringType, StringArgumentType> strings = new EnumMap<>(StringArgumentType.StringType.class);
        private final Map<CommandNode<PlayerMock>, CommandNode<PlayerMock>> copies = new IdentityHashMap<>();

        static RootCommandNode<PlayerMock> copyOf(RootCommandNode<PlayerMock> tree) {
            var types = new EqualTypes();
            var root = new RootCommandNode<PlayerMock>();
            tree.getChildren().forEach(child -> root.addChild(types.copyOf(child)));
            return root;
        }

        private CommandNode<PlayerMock> copyOf(CommandNode<PlayerMock> node) {
            var known = copies.get(node);
            if (known != null) {
                return known;
            }
            ArgumentBuilder<PlayerMock, ?> builder = node instanceof ArgumentCommandNode<PlayerMock, ?> argument
                                                             ? argument(argument.getName(), equalType(argument.getType()))
                                                                       .suggests(suggestionsOf(argument))
                                                             : LiteralArgumentBuilder.literal(node.getName());
            builder.requires(node.getRequirement()).executes(node.getCommand());
            if (node.getRedirect() != null) {
                builder.redirect(copyOf(node.getRedirect()));
            }
            var copy = builder.build();
            copies.put(node, copy);
            node.getChildren().forEach(child -> copy.addChild(copyOf(child)));
            return copy;
        }

        /** {@code server-side-dimension-suggestions}: clients ask for every world. */
        private static SuggestionProvider<PlayerMock> suggestionsOf(ArgumentCommandNode<PlayerMock, ?> argument) {
            return argument.getCustomSuggestions() == null && argument.getType().equals(ArgumentTypes.world())
                           ? (context, builder) -> builder.buildFuture()
                           : argument.getCustomSuggestions();
        }

        private static <T> RequiredArgumentBuilder<PlayerMock, T> argument(String name, ArgumentType<T> type) {
            return RequiredArgumentBuilder.argument(name, type);
        }

        private ArgumentType<?> equalType(ArgumentType<?> type) {
            ArgumentType<?> sent = BrigadierHarness.clientType(type);
            return sent instanceof StringArgumentType string ? strings.computeIfAbsent(string.getType(), ignored -> string) : sent;
        }
    }
}
