package studio.mevera.imperat.bukkit.test;

import com.destroystokyo.paper.brigadier.BukkitBrigadierCommandSource;
import com.destroystokyo.paper.event.brigadier.CommandRegisteredEvent;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.plugin.InvalidDescriptionException;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.BukkitUtil;
import studio.mevera.imperat.backend.capability.impl.PaperLegacyBrigadierRegistration;

import java.io.StringReader;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * What Paper 1.17.1 to 1.20.4 does with commands: it keeps them in a plain command map, builds the Brigadier
 * tree from that map when it has started and on every data reload, and fires {@link CommandRegisteredEvent} for
 * each label. {@link #close()} gives the static command map back to the other tests.
 */
final class LegacyPaperServer implements AutoCloseable {

    /** The server's map has no useful order. Sorted labels let a test decide which of them comes first. */
    private final SimpleCommandMap commandMap;
    private final org.bukkit.command.CommandMap previousCommandMap = BukkitUtil.COMMAND_MAP;
    private RootCommandNode<BukkitBrigadierCommandSource> root = new RootCommandNode<>();

    LegacyPaperServer(Server server) {
        commandMap = new SimpleCommandMap(server, new TreeMap<>());
        BukkitUtil.COMMAND_MAP = commandMap;
    }

    @Override
    public void close() {
        BukkitUtil.COMMAND_MAP = previousCommandMap;
    }

    /** An Imperat on the legacy backend, which MockBukkit's server version would not choose. */
    BukkitImperat<BukkitCommandSource> imperat(String pluginName) {
        Plugin plugin = load(pluginName);
        BukkitImperat<BukkitCommandSource> imperat = BukkitImperat.builder(plugin).build();
        var legacy = new PaperLegacyBrigadierRegistration<BukkitCommandSource>();
        legacy.initialize(plugin, imperat, imperat.backend().adventureProvider());
        try {
            var backend = BukkitImperat.class.getDeclaredField("backend");
            backend.setAccessible(true);
            backend.set(imperat, legacy);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        return imperat;
    }

    /** With an author, whom newer API versions name in a warning about the deprecated event. */
    private static Plugin load(String pluginName) {
        try {
            return MockBukkit.loadWith(PluginMock.class, new PluginDescriptionFile(new StringReader(
                    "name: " + pluginName + "\nversion: 1.0\nmain: " + PluginMock.class.getName() + "\nauthor: Tester")));
        } catch (InvalidDescriptionException e) {
            throw new AssertionError(e);
        }
    }

    Map<String, Command> knownCommands() {
        return commandMap.getKnownCommands();
    }

    /** {@code CraftServer#syncCommands}, which calls {@code BukkitCommandWrapper#register} for each label. */
    void syncCommands() {
        root = new RootCommandNode<>();
        commandMap.getKnownCommands().forEach((label, command) -> {
            var defaultArgs = RequiredArgumentBuilder
                                      .<BukkitBrigadierCommandSource, String>argument("args", StringArgumentType.greedyString())
                                      .executes(context -> 1)
                                      .build();
            LiteralCommandNode<BukkitBrigadierCommandSource> literal =
                    LiteralArgumentBuilder.<BukkitBrigadierCommandSource>literal(label)
                            .requires(permissionOf(command))
                            .executes(context -> 1)
                            .build();
            literal.addChild(defaultArgs);
            var event = new CommandRegisteredEvent<>(label, null, command, root, literal, defaultArgs);
            if (event.callEvent()) {
                root.addChild(event.getLiteral());
            }
        });
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Predicate<BukkitBrigadierCommandSource> permissionOf(Command command) {
        Predicate<CommandSender> permitted = command::testPermissionSilent;
        return (Predicate) permitted;
    }

    LiteralCommandNode<BukkitBrigadierCommandSource> node(String label) {
        return (LiteralCommandNode<BukkitBrigadierCommandSource>) root.getChild(label);
    }

    /** True when {@code label} still has the node Paper gives to a command that knows nothing about Brigadier. */
    boolean hasDefaultNode(String label) {
        return node(label) != null && node(label).getChild("args") != null;
    }

    /** The dispatcher, which runs what a player types since 1.19 and always answers its completions. */
    BrigadierHarness dispatcher() {
        return BrigadierHarness.of(forPlayers(root));
    }

    /**
     * {@code Commands#fillUsableCommands}: a redirect only survives when its target has been copied before it. The
     * packet with the copy has a number for each argument type of the game, and cannot be written with any other type.
     */
    BrigadierHarness client(PlayerMock player) {
        var copy = new RootCommandNode<PlayerMock>();
        var copies = new IdentityHashMap<CommandNode<PlayerMock>, CommandNode<PlayerMock>>();
        copies.put(forPlayers(root), copy);
        copyUsable(forPlayers(root), copy, player, copies);
        return BrigadierHarness.of(copy);
    }

    private static void copyUsable(
            CommandNode<PlayerMock> tree,
            CommandNode<PlayerMock> result,
            PlayerMock player,
            Map<CommandNode<PlayerMock>, CommandNode<PlayerMock>> copies
    ) {
        for (CommandNode<PlayerMock> node : tree.getChildren()) {
            if (!node.canUse(player)) {
                continue;
            }
            var builder = node.createBuilder().requires(source -> true);
            if (builder.getRedirect() != null) {
                builder.redirect(copies.get(builder.getRedirect()));
            }
            if (builder instanceof RequiredArgumentBuilder<?, ?> argument
                        && !(argument.getType() instanceof StringArgumentType)) {
                throw new IllegalArgumentException("Unrecognized argument type " + argument.getType());
            }
            CommandNode<PlayerMock> copy = builder.build();
            copies.put(node, copy);
            result.addChild(copy);
            copyUsable(node, copy, player, copies);
        }
    }

    /** The backend unwraps a plain sender as well, so the tests need no server source for their players. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static CommandNode<PlayerMock> forPlayers(CommandNode<BukkitBrigadierCommandSource> node) {
        return (CommandNode) node;
    }
}
