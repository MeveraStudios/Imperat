package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import studio.mevera.imperat.BrigadierTypeFactory;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitConfigBuilder;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.backend.capability.BukkitCapability;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** Servers whose clients only get text arguments, or that do not know Brigadier at all. */
class BrigadierTypeOnOldServersTest {

    @RootCommand("volume")
    public static final class VolumeCommand {

        @Execute
        public void run(BukkitCommandSource source, @Named("percent") @Suggest({"25", "50"}) int percent) {
            source.reply("volume " + percent);
        }
    }

    /** Runs on the classes of a simulated server, and only returns types of the JDK. */
    public static final class VolumePlugin implements Function<Plugin, String> {

        @Override
        public String apply(Plugin plugin) {
            var builder = BukkitImperat.builder(plugin);
            // Some plugins and libraries look at methods with reflection.
            if (Arrays.stream(BukkitConfigBuilder.class.getMethods()).noneMatch(method -> method.getName().equals("brigadierType"))) {
                throw new AssertionError("no such method");
            }
            var imperat = builder.build();
            imperat.registerCommand(new VolumeCommand());
            return imperat.capability().name();
        }
    }

    private final List<String> typesCreatedFor = new ArrayList<>();

    private BrigadierTypeFactory<BukkitCommandSource> percent() {
        return argument -> {
            typesCreatedFor.add(argument.getName());
            return IntegerArgumentType.integer(0, 100);
        };
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void legacyPaperKeepsItsTextArguments() {
        ServerMock server = MockBukkit.mock();
        var steve = server.addPlayer("Steve");
        try (var paper = new LegacyPaperServer(server)) {
            paper.imperat("Music", builder -> builder.brigadierType(int.class, percent())).registerCommand(new VolumeCommand());
            paper.syncCommands();

            for (String line : List.of("volume 50", "volume 500")) {
                assertTrue(paper.client(steve).accepts(steve, line), line);
                paper.dispatcher().run(steve, line);
                assertEquals(line, steve.nextMessage());
            }
            assertEquals(List.of("25", "50"), paper.dispatcher().suggest(steve, "volume "));
        }
        assertEquals(List.of(), typesCreatedFor);
    }

    @Test
    void theCommandMapDoesNotUseTheType() {
        ServerMock server = MockBukkit.mock();
        var steve = server.addPlayer("Steve");
        var imperat = BukkitImperat.builder(MockBukkit.createMockPlugin()).brigadierType(int.class, percent()).build();
        assertEquals(BukkitCapability.PLAIN_COMMAND_MAP, imperat.capability());

        imperat.registerCommand(new VolumeCommand());

        server.dispatchCommand(steve, "volume 500");
        assertEquals("volume 500", steve.nextMessage());
        assertEquals(List.of(), typesCreatedFor);
    }

    /** As long as the plugin does not register a type, for which Java needs the classes. */
    @Test
    void theBuilderWorksWithoutTheClassesOfBrigadier() throws Exception {
        MockBukkit.mock(new ServerMock() {
            @Override
            public String getBukkitVersion() {
                return "1.12.2-R0.1-SNAPSHOT";
            }
        });
        SimulatedServer simulation = SimulatedServer.without(
                Set.of("com.mojang.brigadier.", "io.papermc.paper.command.brigadier."), List.of("studio.mevera.imperat."));
        Object plugin = simulation.loadClass(VolumePlugin.class.getName()).getConstructor().newInstance();

        assertEquals("PLAIN_COMMAND_MAP", assertDoesNotThrow(() -> start(plugin, simulation.plugin(LegacyPaperServer.load("Music")))));
    }

    @SuppressWarnings("unchecked")
    private static String start(Object imperatPlugin, Plugin plugin) {
        return ((Function<Plugin, String>) imperatPlugin).apply(plugin);
    }
}
