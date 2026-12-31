package org.bukkit.craftbukkit;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import net.minecraft.commands.CommandDispatcher;
import net.minecraft.commands.CommandListenerWrapper;
import net.minecraft.server.MinecraftServer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.command.defaults.BukkitCommand;
import org.bukkit.craftbukkit.command.BukkitCommandWrapper;
import org.bukkit.event.server.ServerLoadEvent;
import org.jetbrains.annotations.NotNull;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;

/**
 * Adds to MockBukkit what Spigot 1.13 to 1.18 does with commands. Commodore finds this class, and the
 * {@code net.minecraft} classes beside it, by their names.
 */
public final class CraftServer extends ServerMock {

    private final MinecraftServer console = new MinecraftServer();
    /**
     * The one of MockBukkit is a view of Paper's dispatcher. {@code BukkitUtil} looks for a field of the type
     * {@code SimpleCommandMap} only once, and has to find that one for the other tests.
     */
    private final CommandMap spigotCommandMap = new SimpleCommandMap(this, new HashMap<>());

    /** What {@code Command#tabComplete} answers on Spigot. Beside Paper's API, Imperat leaves that to an event. */
    private BiFunction<CommandSender, String, List<String>> tabCompleter = (sender, line) -> List.of();

    /** A player and his client, which knows the last command tree the server has sent. */
    public final class CraftPlayer extends PlayerMock {

        private RootCommandNode<CommandListenerWrapper> tree;
        private String question;
        private CompletableFuture<Suggestions> answer;

        private CraftPlayer(String name) {
            super(CraftServer.this, name, UUID.randomUUID());
        }

        @Override
        public void updateCommands() {
            tree = console.getCommandDispatcher().treeFor(this, (context, builder) -> askServer(context.getInput()));
        }

        /** A client waits for one answer at a time. It cancels the question before, and never shows the completions of both. */
        private CompletableFuture<Suggestions> askServer(String line) {
            if (answer != null) {
                answer.cancel(false);
            }
            question = line;
            answer = new CompletableFuture<>();
            return answer;
        }

        public RootCommandNode<CommandListenerWrapper> tree() {
            return tree;
        }

        /** The completions the client shows at the end of {@code line}. */
        public List<String> completionsOf(String line) {
            answer = null;
            var client = new com.mojang.brigadier.CommandDispatcher<>(tree);
            var source = new CommandListenerWrapper(this);
            CompletableFuture<Suggestions> shown = client.getCompletionSuggestions(client.parse(line, source));
            if (answer != null) {
                answer.complete(console.getCommandDispatcher().complete(source, question).join());
            }
            return shown.isDone() ? shown.join().getList().stream().map(Suggestion::getText).sorted().toList() : List.of();
        }

        /** Whether the client shows {@code line} without an error. */
        public boolean accepts(String line) {
            var client = new com.mojang.brigadier.CommandDispatcher<>(tree);
            return !client.parse(line, new CommandListenerWrapper(this)).getReader().canRead();
        }

        /** Clicks a sign that runs {@code line}. */
        public int clickSign(String line) throws CommandSyntaxException {
            return console.getCommandDispatcher().run(new CommandListenerWrapper(this), line);
        }
    }

    /** Stands in the command map for a node of the vanilla dispatcher. */
    private static final class VanillaCommandWrapper extends BukkitCommand {

        private final LiteralCommandNode<CommandListenerWrapper> vanillaCommand;

        VanillaCommandWrapper(CommandNode<CommandListenerWrapper> node) {
            super(node.getName());
            this.vanillaCommand = (LiteralCommandNode<CommandListenerWrapper>) node;
        }

        @Override
        public boolean execute(@NotNull CommandSender sender, @NotNull String label, String @NotNull [] args) {
            return true;
        }
    }

    public CommandMap spigotCommandMap() {
        return spigotCommandMap;
    }

    public BiFunction<CommandSender, String, List<String>> tabCompleter() {
        return tabCompleter;
    }

    public void setTabCompleter(BiFunction<CommandSender, String, List<String>> tabCompleter) {
        this.tabCompleter = tabCompleter;
    }

    public CraftPlayer join(String name) {
        var player = new CraftPlayer(name);
        addPlayer(player);
        player.updateCommands();
        return player;
    }

    public LiteralCommandNode<CommandListenerWrapper> addVanillaCommand(String name) {
        return console.vanillaCommandDispatcher.getBrigadier().register(
                LiteralArgumentBuilder.<CommandListenerWrapper>literal(name).executes(context -> 1));
    }

    /** The node of {@code label} in the dispatcher the server uses now. */
    public CommandNode<CommandListenerWrapper> node(String label) {
        return console.getCommandDispatcher().getBrigadier().getRoot().getChild(label);
    }

    /** What the server does once all plugins are enabled, up to the event. */
    public void enableCommands() {
        for (var node : List.copyOf(console.vanillaCommandDispatcher.getBrigadier().getRoot().getChildren())) {
            spigotCommandMap.register("minecraft", new VanillaCommandWrapper(node));
        }
        syncCommands();
    }

    public void finishLoading(ServerLoadEvent.LoadType type) {
        enableCommands();
        getPluginManager().callEvent(new ServerLoadEvent(type));
    }

    /** Builds a new dispatcher out of the command map, and sends it to the online players. */
    private void syncCommands() {
        var dispatcher = new CommandDispatcher();
        console.commandDispatcher = dispatcher;
        for (Map.Entry<String, Command> entry : spigotCommandMap.getKnownCommands().entrySet()) {
            String label = entry.getKey();
            if (entry.getValue() instanceof VanillaCommandWrapper vanilla) {
                dispatcher.getBrigadier().getRoot().addChild(named(vanilla.vanillaCommand, label));
            } else {
                new BukkitCommandWrapper(this, entry.getValue()).register(dispatcher.getBrigadier(), label);
            }
        }
        getOnlinePlayers().forEach(PlayerMock::updateCommands);
    }

    private static LiteralCommandNode<CommandListenerWrapper> named(LiteralCommandNode<CommandListenerWrapper> node, String label) {
        if (node.getLiteral().equals(label)) {
            return node;
        }
        var clone = new LiteralCommandNode<>(
                label, node.getCommand(), node.getRequirement(), node.getRedirect(), node.getRedirectModifier(), node.isFork());
        node.getChildren().forEach(clone::addChild);
        return clone;
    }
}
