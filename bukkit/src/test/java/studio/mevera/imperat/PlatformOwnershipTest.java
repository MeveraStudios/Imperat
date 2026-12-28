package studio.mevera.imperat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.command.Command;

/** BUG-01: cleanup may only remove what this Imperat instance registered. */
class PlatformOwnershipTest {

    @RootCommand({"greet", "g"})
    public static class Greet {
        @Execute
        public void run(BukkitCommandSource source) {
        }
    }

    private static class Foreign extends org.bukkit.command.Command {
        Foreign(String name) {
            super(name);
        }

        @Override
        public boolean execute(@NotNull CommandSender sender, @NotNull String label, String @NotNull [] args) {
            return true;
        }
    }

    /** Stands in for Paper's wrapper around a Brigadier registration. */
    private static final class Wrapper extends Foreign implements PluginIdentifiableCommand {
        private final Plugin plugin;

        Wrapper(String name, Plugin plugin) {
            super(name);
            this.plugin = plugin;
        }

        @Override
        public @NotNull Plugin getPlugin() {
            return plugin;
        }
    }

    private Plugin pluginA;
    private Plugin pluginB;
    private BukkitImperat<BukkitCommandSource> a;
    private BukkitImperat<BukkitCommandSource> b;

    @BeforeEach
    void setUp() {
        MockBukkit.mock();
        pluginA = MockBukkit.createMockPlugin("Alpha");
        pluginB = MockBukkit.createMockPlugin("Beta");
        a = BukkitImperat.builder(pluginA).build();
        b = BukkitImperat.builder(pluginB).build();
        a.registerCommand(new Greet());
        b.registerCommand(new Greet());
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private static Command<BukkitCommandSource> greet(BukkitImperat<BukkitCommandSource> imperat) {
        return imperat.getCommand("greet");
    }

    @Test
    void bulkCleanupKeepsBuiltInsOtherPluginsAndReplacements() {
        var mine = new InternalBukkitCommand<>(a, greet(a));
        var theirs = new InternalBukkitCommand<>(b, greet(b));
        Map<String, org.bukkit.command.Command> known = new HashMap<>();
        known.put("help", new Foreign("help"));
        known.put("greet", mine);
        known.put("alpha:greet", mine);
        known.put("beta:greet", theirs);
        known.put("g", new Foreign("g"));

        OwnedBukkitCommands.removeAll(known, a, List.of(greet(a)), false);
        OwnedBukkitCommands.removeAll(known, a, List.of(greet(a)), false);

        assertEquals(Set.of("help", "beta:greet", "g"), known.keySet());
    }

    @Test
    void removingOneCommandLeavesAnotherOwnersSameNameAlone() {
        Map<String, org.bukkit.command.Command> known = new HashMap<>();
        known.put("greet", new InternalBukkitCommand<>(b, greet(b)));
        known.put("alpha:greet", new InternalBukkitCommand<>(a, greet(a)));

        OwnedBukkitCommands.remove(known, a, greet(a), false);

        assertEquals(Set.of("greet"), known.keySet());
    }

    @Test
    void brigadierWrappersAreMatchedByPluginAndLabel() {
        Map<String, org.bukkit.command.Command> known = new HashMap<>();
        known.put("greet", new Wrapper("greet", pluginA));
        known.put("g", new Wrapper("g", pluginA));
        known.put("alpha:g", new Wrapper("g", pluginA));
        known.put("beta:greet", new Wrapper("greet", pluginB));
        known.put("other", new Wrapper("other", pluginA));

        OwnedBukkitCommands.remove(known, a, greet(a), true);

        assertEquals(Set.of("beta:greet", "other"), known.keySet());
    }
}
