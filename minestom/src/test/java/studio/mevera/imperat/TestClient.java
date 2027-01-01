package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.LiteralMessage;
import com.mojang.brigadier.Message;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.ArgumentParserType;
import net.minestom.server.entity.Player;
import net.minestom.server.event.EventDispatcher;
import net.minestom.server.event.player.PlayerPacketEvent;
import net.minestom.server.listener.TabCompleteListener;
import net.minestom.server.network.NetworkBuffer;
import net.minestom.server.network.packet.client.play.ClientTabCompletePacket;
import net.minestom.server.network.packet.server.SendablePacket;
import net.minestom.server.network.packet.server.play.DeclareCommandsPacket;
import net.minestom.server.network.packet.server.play.TabCompletePacket;
import net.minestom.server.network.player.GameProfile;
import net.minestom.server.network.player.PlayerConnection;
import org.jetbrains.annotations.NotNull;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * A player and his client. The client only knows the commands packet: it reads the bytes, builds Brigadier's tree from
 * them like Minecraft does and asks the server when a node tells it to.
 */
final class TestClient {

    final List<String> messages = new ArrayList<>();
    private final BlockingQueue<TabCompletePacket> answers = new LinkedBlockingQueue<>();
    private final Player player;
    private Runnable afterQuestion = () -> {
    };

    TestClient(String name) {
        player = new Player(new Connection(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name)) {
            @Override
            public void sendMessage(@NotNull Component message) {
                messages.add(((TextComponent) message).content());
            }
        };
    }

    void execute(String command) {
        MinecraftServer.getCommandManager().execute(player, command);
    }

    // ---------------------------------------------------------------- the commands packet

    /** What Minestom sends to this player, after a trip through the network buffer. */
    List<Node> commands() {
        DeclareCommandsPacket sent = MinecraftServer.getCommandManager().createDeclareCommandsPacket(player);
        byte[] bytes = NetworkBuffer.makeArray(DeclareCommandsPacket.SERIALIZER, sent);

        NetworkBuffer buffer = NetworkBuffer.wrap(bytes, 0, bytes.length);
        DeclareCommandsPacket received = DeclareCommandsPacket.SERIALIZER.read(buffer);

        assertThat(buffer.readableBytes()).as("bytes left over").isZero();
        assertThat(received.rootIndex()).isEqualTo(sent.rootIndex());
        List<Node> nodes = nodesOf(received);
        assertThat(nodes).isEqualTo(nodesOf(sent));
        return nodes;
    }

    /**
     * The tree as text, for example {@code home{set{<name?>}}}. The question mark stands for asking the server. Siblings are
     * in alphabetical order: Java may list the methods of a command class in another order with every run.
     */
    String tree() {
        List<Node> nodes = commands();
        return tree(nodes, nodes.stream().filter(node -> (node.flags & 3) == 0).findFirst().orElseThrow());
    }

    private static String tree(List<Node> nodes, Node node) {
        return node.children.stream().map(nodes::get).sorted(Comparator.comparing(Node::toString)).map(child -> {
            String below = tree(nodes, child);
            return child + (below.isEmpty() ? "" : "{" + below + "}");
        }).collect(Collectors.joining(", "));
    }

    /** The node that the client is at when it has read {@code names}. */
    Node node(String... names) {
        List<Node> nodes = commands();
        Node node = nodes.stream().filter(candidate -> (candidate.flags & 3) == 0).findFirst().orElseThrow();
        for (String name : names) {
            node = node.children.stream().map(nodes::get).filter(child -> child.name.equals(name)).findFirst()
                           .orElseThrow(() -> new AssertionError("No node for " + name + " in " + tree()));
        }
        return node;
    }

    private static List<Node> nodesOf(DeclareCommandsPacket packet) {
        return packet.nodes().stream().map(Node::of).toList();
    }

    /** The nodes of the packet are a class with public fields in older Minestom versions, and a record in newer ones. */
    record Node(byte flags, List<Integer> children, String name, ArgumentParserType parser, List<Byte> properties, String suggestions) {

        private static Node of(Object node) {
            byte[] properties = read(node, "properties");
            List<Byte> propertyList = new ArrayList<>();
            for (int i = 0; properties != null && i < properties.length; i++) {
                propertyList.add(properties[i]);
            }
            int[] children = read(node, "children");
            return new Node(read(node, "flags"), Arrays.stream(children).boxed().toList(), read(node, "name"), read(node, "parser"),
                    propertyList, read(node, "suggestionsType"));
        }

        @SuppressWarnings("unchecked")
        private static <T> T read(Object node, String name) {
            try {
                var field = node.getClass().getDeclaredField(name);
                field.setAccessible(true);
                return (T) field.get(node);
            } catch (ReflectiveOperationException ex) {
                throw new AssertionError(ex);
            }
        }

        /** The name of the parser, and the properties as hexadecimal digits. */
        String parserAndProperties() {
            return (parser + " " + properties.stream().map(HexFormat.of()::toHexDigits).collect(Collectors.joining())).trim();
        }

        boolean isLiteral() {
            return (flags & 3) == 1;
        }

        boolean asksServer() {
            return suggestions.equals("minecraft:ask_server");
        }

        @Override
        public String toString() {
            return isLiteral() ? name : "<" + name + (asksServer() ? "?" : "") + ">";
        }
    }

    // ---------------------------------------------------------------- what the player sees

    /** Whether the client shows {@code line} without an error. */
    boolean accepts(String line) {
        return !new Question().dispatcher.parse(line.substring(1), this).getReader().canRead();
    }

    /** The lines that the client offers when {@code line} is in the chat box. */
    List<String> completedLines(String line) {
        Question question = new Question();
        StringReader reader = new StringReader(line);
        reader.skip();
        CompletableFuture<Suggestions> shown = question.dispatcher.getCompletionSuggestions(question.dispatcher.parse(reader, this));
        if (question.pending != null) {
            question.pending.complete(ask(line));
        }
        return shown.isDone() ? shown.join().getList().stream().map(suggestion -> suggestion.apply(line)).sorted().toList() : null;
    }

    /** The words that the client offers, or null if it waits in vain. */
    List<String> completions(String line) {
        List<String> lines = completedLines(line);
        int lastWord = line.lastIndexOf(' ') + 1;
        return lines == null ? null : lines.stream().map(completed -> completed.substring(lastWord)).toList();
    }

    /** What the server answers to a client that asks although no node tells it to. */
    List<String> askServer(String line) {
        return ask(line).getList().stream().map(Suggestion::getText).toList();
    }

    /** What the client shows beside the completions that have a tooltip, by completion. */
    Map<String, String> tooltips(String line) {
        return ask(line).getList().stream().filter(suggestion -> suggestion.getTooltip() != null)
                       .collect(Collectors.toMap(Suggestion::getText, suggestion -> suggestion.getTooltip().getString()));
    }

    /** Runs {@code action} as soon as the server has dealt with a question. */
    void whenAsked(Runnable action) {
        afterQuestion = action;
    }

    private Suggestions ask(String line) {
        var packet = new ClientTabCompletePacket(7, line);
        // the steps of Minestom's PacketListenerManager
        PlayerPacketEvent event = new PlayerPacketEvent(player, packet);
        EventDispatcher.call(event);
        if (!event.isCancelled()) {
            TabCompleteListener.listener(packet, player);
        }
        afterQuestion.run();
        TabCompletePacket answer;
        try {
            answer = answers.poll(event.isCancelled() ? 10 : 0, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            throw new AssertionError(ex);
        }
        if (answer == null) {
            throw new AssertionError("The client asked for '" + line + "' and the server did not answer");
        }
        assertThat(answer.transactionId()).isEqualTo(7);
        StringRange range = new StringRange(answer.start(), answer.start() + answer.length());
        assertThat(range.getEnd()).as("end of the completed text").isEqualTo(line.length());
        return new Suggestions(range, answer.matches().stream().map(match -> new Suggestion(range, match.match(), tooltipOf(match))).toList());
    }

    private static Message tooltipOf(TabCompletePacket.Match match) {
        return match.tooltip() == null ? null : new LiteralMessage(((TextComponent) match.tooltip()).content());
    }

    /** One look at the completions. A client waits for one answer at a time, and cancels the question before. */
    private final class Question {

        private final CommandDispatcher<TestClient> dispatcher = new CommandDispatcher<>();
        private CompletableFuture<Suggestions> pending;

        private Question() {
            List<Node> nodes = commands();
            nodes.stream().filter(node -> (node.flags & 3) == 0)
                    .flatMap(root -> root.children.stream())
                    .forEach(child -> dispatcher.getRoot().addChild(build(nodes, nodes.get(child)).build()));
        }

        private ArgumentBuilder<TestClient, ?> build(List<Node> nodes, Node node) {
            ArgumentBuilder<TestClient, ?> builder;
            if (node.isLiteral()) {
                builder = LiteralArgumentBuilder.literal(node.name);
            } else {
                var argument = RequiredArgumentBuilder.<TestClient, Object>argument(node.name, clientType(node));
                builder = node.asksServer() ? argument.suggests((context, ignored) -> askLater()) : argument;
            }
            node.children.forEach(child -> builder.then(build(nodes, nodes.get(child))));
            return builder.executes(context -> 1);
        }

        private CompletableFuture<Suggestions> askLater() {
            if (pending != null) {
                pending.cancel(false);
            }
            pending = new CompletableFuture<>();
            return pending;
        }
    }

    @SuppressWarnings("unchecked")
    private static ArgumentType<Object> clientType(Node node) {
        String parser = node.parser.name();
        return (ArgumentType<Object>) (ArgumentType<?>) switch (parser) {
            case "BOOL" -> BoolArgumentType.bool();
            case "INTEGER" -> integerType(node.properties);
            case "LONG" -> LongArgumentType.longArg();
            case "FLOAT" -> FloatArgumentType.floatArg();
            case "DOUBLE" -> DoubleArgumentType.doubleArg();
            case "STRING" -> switch (node.properties.getFirst()) {
                case 0 -> StringArgumentType.word();
                case 1 -> StringArgumentType.string();
                default -> StringArgumentType.greedyString();
            };
            case "WORD" -> StringArgumentType.word();
            case "QUOTED_STRING" -> StringArgumentType.string();
            case "GREEDY_STRING" -> StringArgumentType.greedyString();
            case "VEC3", "BLOCK_POS" -> new MinecraftType(parser, 3);
            default -> new MinecraftType(parser, 1);
        };
    }

    private static IntegerArgumentType integerType(List<Byte> properties) {
        ByteBuffer buffer = ByteBuffer.allocate(properties.size());
        properties.forEach(buffer::put);
        buffer.flip();
        byte limits = buffer.get();
        int min = (limits & 1) == 0 ? Integer.MIN_VALUE : buffer.getInt();
        int max = (limits & 2) == 0 ? Integer.MAX_VALUE : buffer.getInt();
        return IntegerArgumentType.integer(min, max);
    }

    /** Stands for the types that only Minecraft has. Offers the name of the parser for what the client would list. */
    private record MinecraftType(String parser, int tokens) implements ArgumentType<Object> {

        @Override
        public Object parse(StringReader reader) throws CommandSyntaxException {
            for (int i = 0; i < tokens; i++) {
                if (i > 0) {
                    reader.expect(' ');
                }
                if (!reader.canRead() || reader.peek() == '-') {
                    throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.readerExpectedSymbol().createWithContext(reader, parser);
                }
                while (reader.canRead() && reader.peek() != ' ') {
                    reader.skip();
                }
            }
            return parser;
        }

        @Override
        public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
            boolean hasList = !parser.equals("UUID") && !parser.equals("RESOURCE_LOCATION") && !parser.equals("TIME");
            return hasList && parser.startsWith(builder.getRemaining()) ? builder.suggest(parser).buildFuture() : Suggestions.empty();
        }
    }

    private final class Connection extends PlayerConnection {

        @Override
        public void sendPacket(@NotNull SendablePacket packet) {
            if (packet instanceof TabCompletePacket answer) {
                answers.add(answer);
            }
        }

        @Override
        public @NotNull SocketAddress getRemoteAddress() {
            return InetSocketAddress.createUnresolved("localhost", 25565);
        }
    }
}
