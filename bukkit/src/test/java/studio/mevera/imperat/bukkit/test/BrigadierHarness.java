package studio.mevera.imperat.bukkit.test;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import io.papermc.paper.command.brigadier.argument.CustomArgumentType;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BaseBrigadierManager;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.FlagTokenArgumentType;
import studio.mevera.imperat.PermissiveStringArgumentType;
import studio.mevera.imperat.command.arguments.Argument;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** The shared tree builder mounted on a real Brigadier dispatcher, by default with string-only argument types. */
final class BrigadierHarness {

    private static class StringTypes extends BaseBrigadierManager<BukkitCommandSource> {

        private final BukkitImperat<BukkitCommandSource> imperat;

        StringTypes(BukkitImperat<BukkitCommandSource> imperat) {
            super(imperat);
            this.imperat = imperat;
        }

        @Override
        public BukkitCommandSource wrapCommandSource(Object source) {
            return imperat.wrapSender(source);
        }

        @Override
        public ArgumentType<?> getArgumentType(Argument<BukkitCommandSource> parameter) {
            return getStringArgType(parameter);
        }
    }

    private static final class NativeTypes extends StringTypes {

        NativeTypes(BukkitImperat<BukkitCommandSource> imperat) {
            super(imperat);
        }

        @Override
        public ArgumentType<?> getArgumentType(Argument<BukkitCommandSource> parameter) {
            if (parameter.valueType() == Integer.class) {
                return IntegerArgumentType.integer();
            }
            return parameter.valueType() == Boolean.class ? BoolArgumentType.bool() : super.getArgumentType(parameter);
        }
    }

    private final CommandDispatcher<PlayerMock> dispatcher = new CommandDispatcher<>();

    BrigadierHarness(BukkitImperat<BukkitCommandSource> imperat, String command) {
        this(new StringTypes(imperat), imperat, command);
    }

    BrigadierHarness(
            BaseBrigadierManager<BukkitCommandSource> manager,
            BukkitImperat<BukkitCommandSource> imperat,
            String command
    ) {
        dispatcher.getRoot().addChild(manager.<PlayerMock>parseCommandIntoNode(
                Objects.requireNonNull(imperat.getCommand(command))));
    }

    /** With types that reject other input themselves, for numbers and booleans. */
    static BrigadierHarness withNativeTypes(BukkitImperat<BukkitCommandSource> imperat, String command) {
        return new BrigadierHarness(new NativeTypes(imperat), imperat, command);
    }

    /**
     * The same tree as a client receives it from Paper: every custom argument type arrives as a plain
     * string, while Brigadier's own types, shared children and redirects stay as they are.
     */
    BrigadierHarness asClient() {
        var client = new BrigadierHarness();
        var copies = new IdentityHashMap<CommandNode<PlayerMock>, CommandNode<PlayerMock>>();
        copies.put(dispatcher.getRoot(), client.dispatcher.getRoot());
        dispatcher.getRoot().getChildren()
                .forEach(child -> client.dispatcher.getRoot().addChild(clientCopy(child, copies)));
        return client;
    }

    private static CommandNode<PlayerMock> clientCopy(
            CommandNode<PlayerMock> node,
            Map<CommandNode<PlayerMock>, CommandNode<PlayerMock>> copies
    ) {
        var existing = copies.get(node);
        if (existing != null) {
            return existing;
        }
        ArgumentBuilder<PlayerMock, ?> builder = node instanceof ArgumentCommandNode<PlayerMock, ?> argument
                                                         ? RequiredArgumentBuilder.argument(argument.getName(), clientType(argument.getType()))
                                                         : LiteralArgumentBuilder.literal(node.getName());
        builder.executes(node.getCommand());
        if (node.getRedirect() != null) {
            builder.redirect(clientCopy(node.getRedirect(), copies));
            var copy = builder.build();
            copies.put(node, copy);
            return copy;
        }
        var copy = builder.build();
        copies.put(node, copy);
        node.getChildren().forEach(child -> copy.addChild(clientCopy(child, copies)));
        return copy;
    }

    static ArgumentType<?> clientType(ArgumentType<?> type) {
        if (type instanceof CustomArgumentType<?, ?> custom) {
            return custom.getNativeType();
        }
        return type instanceof PermissiveStringArgumentType || type instanceof FlagTokenArgumentType
                       ? StringArgumentType.string()
                       : type;
    }

    private BrigadierHarness() {
    }

    /** The node of the command, as a platform registers it. */
    LiteralCommandNode<PlayerMock> command() {
        return (LiteralCommandNode<PlayerMock>) dispatcher.getRoot().getChildren().iterator().next();
    }

    RootCommandNode<PlayerMock> root() {
        return dispatcher.getRoot();
    }

    /** A dispatcher that already has its commands. */
    static BrigadierHarness of(CommandNode<PlayerMock> root) {
        var harness = new BrigadierHarness();
        root.getChildren().forEach(harness.dispatcher.getRoot()::addChild);
        return harness;
    }

    /**
     * Adds commands that run others: what {@code /execute} has for that, which is {@code run}, and {@code as} in front
     * of it, {@code /return run}, and a plugin's {@code /sudo} without such a word. {@code /execute everyone} stands for
     * {@code /execute as @a}, which runs the command once for each player.
     */
    BrigadierHarness withExecute() {
        CommandNode<PlayerMock> execute = dispatcher.register(LiteralArgumentBuilder.<PlayerMock>literal("execute"));
        execute.addChild(LiteralArgumentBuilder.<PlayerMock>literal("run").redirect(dispatcher.getRoot()).build());
        execute.addChild(LiteralArgumentBuilder.<PlayerMock>literal("as")
                                 .then(RequiredArgumentBuilder.<PlayerMock, String>argument("targets", StringArgumentType.word())
                                               .redirect(execute))
                                 .build());
        execute.addChild(LiteralArgumentBuilder.<PlayerMock>literal("everyone")
                                 .fork(execute, context -> List.copyOf(context.getSource().getServer().getOnlinePlayers()))
                                 .build());
        dispatcher.register(LiteralArgumentBuilder.<PlayerMock>literal("return")
                                    .then(LiteralArgumentBuilder.<PlayerMock>literal("run").redirect(dispatcher.getRoot())));
        dispatcher.register(LiteralArgumentBuilder.<PlayerMock>literal("sudo").redirect(dispatcher.getRoot()));
        return this;
    }

    /** Adds another label of {@code command} the way Paper 1.21.4 does it: the label leads to the command's node. */
    BrigadierHarness withLabel(String label, String command) {
        CommandNode<PlayerMock> target = dispatcher.getRoot().getChild(command);
        dispatcher.register(LiteralArgumentBuilder.<PlayerMock>literal(label).executes(target.getCommand()).redirect(target));
        return this;
    }

    /** True when Brigadier consumes the whole line and would run it. */
    boolean accepts(PlayerMock player, String line) {
        ParseResults<PlayerMock> parse = dispatcher.parse(line, player);
        return !parse.getReader().canRead()
                       && parse.getContext().getLastChild().getCommand() != null;
    }

    /** Runs the line, which Brigadier has to accept. A slash in front is skipped, but stays in the line. */
    void run(PlayerMock player, String line) {
        try {
            dispatcher.execute(behindSlash(line), player);
        } catch (CommandSyntaxException e) {
            throw new AssertionError(line, e);
        }
    }

    /** How a server reads a line that still has its slash. */
    private static StringReader behindSlash(String line) {
        StringReader reader = new StringReader(line);
        if (line.startsWith("/")) {
            reader.skip();
        }
        return reader;
    }

    /** The name of the node that consumes {@code token} when {@code line} is parsed. */
    String nodeConsuming(PlayerMock player, String line, String token) {
        var context = dispatcher.parse(line, player).getContext();
        for (var scope = context; scope != null; scope = scope.getChild()) {
            for (var parsed : scope.getNodes()) {
                if (parsed.getRange().get(line).equals(token)) {
                    return parsed.getNode().getName();
                }
            }
        }
        return null;
    }

    /** The names of the nodes that may follow a complete {@code line}, which players see as usage hints. */
    List<String> hintsAfter(PlayerMock player, String line) {
        var nodes = dispatcher.parse(line, player).getContext().getLastChild().getNodes();
        return nodes.get(nodes.size() - 1).getNode().getChildren().stream()
                       .filter(node -> node.canUse(player)).map(CommandNode::getName).toList();
    }

    /** Whether any node can take the word at the end of {@code line}. Without one a client does not ask for suggestions. */
    boolean expectsWordAtEnd(PlayerMock player, String line) {
        return !dispatcher.parse(line, player).getContext().findSuggestionContext(line.length()).parent.getChildren().isEmpty();
    }

    /** The suggestions with the text they replace. A slash in front of the line is skipped, but stays in the line. */
    List<Suggestion> suggestions(PlayerMock player, String line) {
        return complete(player, behindSlash(line)).join().getList();
    }

    List<String> suggest(PlayerMock player, String line) {
        return suggestAsync(player, line).join();
    }

    /** What {@code line} becomes when the player accepts one of its suggestions, for each of them. */
    List<String> linesAfterSuggestion(PlayerMock player, String line) {
        return complete(player, new StringReader(line)).join()
                       .getList().stream().map(suggestion -> suggestion.apply(line)).toList();
    }

    /** Asks for suggestions on the calling thread, like a server does on its main thread. */
    CompletableFuture<List<String>> suggestAsync(PlayerMock player, String line) {
        return complete(player, new StringReader(line)).thenApply(suggestions ->
                suggestions.getList().stream().map(suggestion -> suggestion.getText()).toList());
    }

    private CompletableFuture<Suggestions> complete(PlayerMock player, StringReader line) {
        checkQuestions(player, dispatcher.getRoot(), Collections.newSetFromMap(new IdentityHashMap<>()));
        return dispatcher.getCompletionSuggestions(dispatcher.parse(line, player));
    }

    /** The server answers any number of questions, but then the client shows nothing, see {@link AskingClient}. */
    private static void checkQuestions(PlayerMock player, CommandNode<PlayerMock> node, Set<CommandNode<PlayerMock>> checked) {
        if (!checked.add(node)) {
            return;
        }
        var visible = node.getChildren().stream().filter(child -> child.canUse(player)).toList();
        var asking = visible.stream().filter(AskingClient::asks).map(CommandNode::getName).toList();
        if (asking.size() > 1) {
            throw new AssertionError("After <" + node.getName() + "> the client asks for each of " + asking);
        }
        visible.forEach(child -> checkQuestions(player, child, checked));
    }
}
