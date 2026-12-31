package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.tree.CommandNode;
import org.bukkit.command.CommandSender;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.event.server.ServerLoadEvent.LoadType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Spigot builds a new dispatcher out of its command map once all plugins are enabled, which leaves only a generic
 * {@code args} node of every plugin command. Imperat has to put its own nodes back.
 */
class CommodoreServerStartTest extends SpigotServerTest {

    /** One alias comes before the name in the alphabet and one after it: the server sends them in that order. */
    @RootCommand({"greet", "ahoy", "welcome"})
    public static class Greet {
        @Execute
        public void run(BukkitCommandSource source, @Named("who") @Suggest("alice") String who, @Flag({"title", "t"}) @Suggest("sir") String title) {
        }

        @SubCommand("all")
        public void all(BukkitCommandSource source) {
        }
    }

    /** The aliases of the subcommands also come before and after their names. */
    @RootCommand("mute")
    public static class Mute {
        @Execute
        public void run(BukkitCommandSource source, @Named("who") String who) {
        }

        @SubCommand({"remove", "delete", "undo"})
        public static class Remove {
            @Execute
            public void run(BukkitCommandSource source, @Named("id") @Suggest("17") String id, @Flag({"reason", "r"}) String reason) {
            }

            @SubCommand({"many", "all", "several"})
            public void many(BukkitCommandSource source, @Named("ids") @Suggest("18") String ids, @Flag({"before", "b"}) String before) {
            }
        }
    }

    @RootCommand({"vanish", "hide"})
    @Permission("vanish.use")
    public static class Vanish {
        @Execute
        public void run(BukkitCommandSource source) {
        }
    }

    /** Has the name of a vanilla command. */
    @RootCommand("tell")
    public static class Tell {
        @Execute
        public void run(BukkitCommandSource source, @Named("text") String text) {
        }
    }

    private static final class ForeignCommand extends org.bukkit.command.Command {
        ForeignCommand(String name) {
            super(name);
        }

        @Override
        public boolean execute(@NotNull CommandSender sender, @NotNull String label, String @NotNull [] args) {
            return true;
        }
    }

    private static final String SERVER_LOAD_EVENT = "org.bukkit.event.server.ServerLoadEvent";

    /** {@code /reload} up to the point where the plugins are enabled again. */
    private void beginReload() {
        disablePlugin();
        server.spigotCommandMap().clearCommands();
        enablePlugin(NOT_ON_SPIGOT);
    }

    private static Set<String> childrenOf(CommandNode<?> node) {
        return node.getChildren().stream().map(CommandNode::getName).collect(Collectors.toSet());
    }

    private void assertImperatTree(String... labels) {
        for (String label : labels) {
            assertNotNull(server.node(label), "/" + label);
            assertTrue(childrenOf(server.node(label)).containsAll(Set.of("all", "who")), "/" + label);
        }
    }

    private void assertGone(String... labels) {
        for (String label : labels) {
            assertNull(server.node(label), "/" + label);
        }
    }

    /** What the client of {@code player} knows about what may follow {@code label}. */
    private static Set<String> hintsAfter(String label, CraftServer.CraftPlayer player) {
        return childrenOf(player.tree().getChild(label));
    }

    @ParameterizedTest
    @EnumSource(LoadType.class)
    void theTreeIsThereOnceTheServerHasLoaded(LoadType type) {
        imperat.registerCommand(new Greet());

        server.enableCommands();
        assertEquals(Set.of("args"), childrenOf(server.node("greet")), "what Spigot leaves of the tree");

        server.finishLoading(type);
        assertImperatTree("greet", "ahoy", "welcome");
    }

    @Test
    void aReloadBringsTheNewTree() {
        imperat.registerCommand(new Greet());
        server.finishLoading(LoadType.STARTUP);
        var online = server.join("Steve");

        beginReload();
        imperat.registerCommand(new Greet());
        server.finishLoading(LoadType.RELOAD);

        assertImperatTree("greet", "ahoy", "welcome");
        assertEquals(Set.of("all", "who"), hintsAfter("greet", online), "the server sent its tree before the event");
    }

    @Test
    void aCommandThatIsNotRegisteredAgainEndsWithTheReload() {
        imperat.registerCommand(new Greet());
        server.finishLoading(LoadType.STARTUP);

        beginReload();
        server.finishLoading(LoadType.RELOAD);

        assertGone("greet", "ahoy", "welcome", "greeter:greet", "minecraft:greet");
    }

    /** Bukkit's own node accepts any input under every label, and the tree must not be worse than that. */
    @ParameterizedTest
    @ValueSource(strings = {"greet", "ahoy", "welcome"})
    void theClientCompletesArgumentsUnderEveryLabel(String label) {
        imperat.registerCommand(new Greet());
        server.finishLoading(LoadType.STARTUP);
        var player = server.join("Steve");

        assertEquals(List.of("-t", "-title", "alice", "all"), player.completionsOf(label + " "));
        assertEquals(List.of("sir"), player.completionsOf(label + " -title "));
        assertEquals(List.of("alice", "all"), player.completionsOf(label + " -title sir a"));
    }

    @ParameterizedTest
    @CsvSource({"remove, many", "remove, all", "delete, many", "delete, all", "delete, several", "undo, many", "undo, all"})
    void theClientCompletesArgumentsUnderEverySubcommandAlias(String remove, String many) {
        imperat.registerCommand(new Mute());
        server.finishLoading(LoadType.STARTUP);
        var player = server.join("Steve");

        String line = "mute " + remove + " ";
        assertEquals(List.of("-r", "-reason", "17", "all", "many", "several"), player.completionsOf(line));
        line += many + " ";
        assertEquals(List.of("-b", "-before", "18"), player.completionsOf(line));
    }

    @Test
    void everyLabelNeedsThePermission() {
        imperat.registerCommand(new Vanish());
        server.finishLoading(LoadType.STARTUP);
        var player = server.join("Steve");

        assertNull(player.tree().getChild("vanish"));
        assertNull(player.tree().getChild("hide"));

        player.addAttachment(MockBukkit.createMockPlugin("Permissions"), "vanish.use", true);
        player.updateCommands();
        assertNotNull(player.tree().getChild("vanish").getCommand());
        assertNotNull(player.tree().getChild("hide").getCommand());
    }

    @Test
    void aCommandUnregisteredDuringTheStartDoesNotComeBack() {
        imperat.registerCommand(new Greet());
        imperat.unregisterCommand("greet");

        server.finishLoading(LoadType.STARTUP);

        assertGone("greet", "ahoy", "welcome", "greeter:greet", "minecraft:greet");
    }

    @Test
    void aCommandUnregisteredRightBeforeTheEventDoesNotComeBack() {
        imperat.registerCommand(new Greet());
        server.enableCommands();
        imperat.unregisterCommand("greet");

        server.getPluginManager().callEvent(new ServerLoadEvent(LoadType.STARTUP));

        assertGone("greet", "ahoy", "welcome", "greeter:greet");
    }

    @Test
    void aCommandUnregisteredInARunningServerIsGoneAtOnce() {
        imperat.registerCommand(new Greet());
        imperat.registerCommand(new Vanish());
        server.finishLoading(LoadType.STARTUP);

        imperat.unregisterCommand("greet");
        assertGone("greet", "ahoy", "welcome", "greeter:greet");
        assertNotNull(server.node("vanish"));

        server.finishLoading(LoadType.RELOAD);
        assertGone("greet", "ahoy", "welcome", "greeter:greet", "minecraft:greet");
        assertNotNull(server.node("vanish"));
    }

    @Test
    void aCommandCanBeRegisteredAgain() {
        imperat.registerCommand(new Greet());
        imperat.unregisterCommand("greet");
        imperat.registerCommand(new Greet());

        server.finishLoading(LoadType.STARTUP);

        assertImperatTree("greet", "ahoy", "welcome");
    }

    @Test
    void aCommandRegisteredInARunningServerIsThereAtOnce() {
        server.finishLoading(LoadType.STARTUP);

        imperat.registerCommand(new Greet());

        assertImperatTree("greet", "ahoy", "welcome");
        assertEquals(Set.of("all", "who"), hintsAfter("greet", server.join("Steve")));
    }

    @Test
    void playersWhoAreOnlineSeeALateRegistrationInTheNextTick() {
        server.finishLoading(LoadType.STARTUP);
        var player = server.join("Steve");

        imperat.registerCommand(new Greet());
        imperat.registerCommand(new Mute());
        assertNull(player.tree().getChild("greet"));
        var before = player.tree();
        server.getScheduler().performOneTick();
        assertEquals(Set.of("all", "who"), hintsAfter("ahoy", player));
        assertNotNull(player.tree().getChild("mute"));
        var after = player.tree();
        assertNotSame(before, after);
        server.getScheduler().performTicks(5);
        assertSame(after, player.tree(), "one update is enough for both commands");

        imperat.unregisterCommand("greet");
        server.getScheduler().performOneTick();
        assertNull(player.tree().getChild("greet"));
        assertNull(player.tree().getChild("ahoy"));
        assertNotNull(player.tree().getChild("mute"));
    }

    /** The scheduler of the server refuses tasks of such a plugin. */
    @Test
    void aPluginThatIsBeingDisabledMayUnregisterItsCommands() {
        imperat.registerCommand(new Greet());
        server.finishLoading(LoadType.STARTUP);
        server.join("Steve");
        disablePlugin();

        assertDoesNotThrow(() -> imperat.unregisterAllCommands());

        assertGone("greet", "ahoy", "welcome");
    }

    /** Bukkit gives a label to the plugin whose command has it as its name, not to an alias. */
    @Test
    void aLabelThatBelongsToAnotherPluginIsLeftAlone() {
        imperat.registerCommand(new Greet());
        server.spigotCommandMap().register("other", new ForeignCommand("ahoy"));

        server.finishLoading(LoadType.STARTUP);

        assertImperatTree("greet", "welcome");
        assertEquals(Set.of("args"), childrenOf(server.node("ahoy")));
    }

    @Test
    void aVanillaCommandOfTheSameNameStaysWhatItIs() {
        var vanilla = server.addVanillaCommand("tell");
        imperat.registerCommand(new Tell());

        server.finishLoading(LoadType.STARTUP);
        var player = server.join("Steve");
        assertEquals(Set.of("text"), hintsAfter("tell", player));
        assertSame(vanilla.getCommand(), server.node("minecraft:tell").getCommand());
        assertNotNull(player.tree().getChild("minecraft:tell"));

        imperat.unregisterCommand("tell");
        assertGone("tell");
        assertSame(vanilla.getCommand(), server.node("minecraft:tell").getCommand());
    }

    @Test
    void aVanillaCommandReturnsWhenItsReplacementIsUnregisteredDuringTheStart() {
        var vanilla = server.addVanillaCommand("tell");
        imperat.registerCommand(new Tell());
        imperat.unregisterCommand("tell");

        server.finishLoading(LoadType.STARTUP);

        assertSame(vanilla, server.node("tell"));
    }

    /** Spigot 1.13.0 does not tell when it has loaded. Its first tick comes after that. */
    @Test
    void aServerWithoutTheEventGetsTheTreeInItsNextTick() {
        disablePlugin();
        var missingClasses = new HashSet<>(NOT_ON_SPIGOT);
        missingClasses.add(SERVER_LOAD_EVENT);
        enablePlugin(missingClasses);
        imperat.registerCommand(new Greet());

        server.finishLoading(LoadType.STARTUP);
        assertEquals(Set.of("args"), childrenOf(server.node("greet")));

        server.getScheduler().performOneTick();
        assertImperatTree("greet", "ahoy", "welcome");
    }
}
