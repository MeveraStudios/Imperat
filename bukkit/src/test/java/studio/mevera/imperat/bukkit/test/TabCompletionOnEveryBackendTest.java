package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.bukkit.command.CommandSender;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.brigadier.PaperCommandsMock;
import org.mockbukkit.mockbukkit.plugin.lifecycle.event.LifecycleEventRunnerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.backend.capability.BukkitCapability;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.SuggestionContext;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.IntSupplier;

/** Either Paper's asynchronous event completes a command or the command itself does, whatever the backend. */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class TabCompletionOnEveryBackendTest {

    private static final String BRIGADIER = "com.mojang.brigadier.tree.CommandNode";
    private static final String REGISTERED_EVENT = "com.destroystokyo.paper.event.brigadier.CommandRegisteredEvent";
    private static final String TAB_EVENT = "com.destroystokyo.paper.event.server.AsyncTabCompleteEvent";
    private static final String WARDEN = "org.bukkit.entity.Warden";
    private static final String COMMANDS = "io.papermc.paper.command.brigadier.Commands";
    private static final String LIFECYCLE_EVENTS = "io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents";

    /** The sets of probed classes found on real servers. */
    enum ServerClasses {
        OLD_SPIGOT(),
        OLD_PAPER(TAB_EVENT),
        SPIGOT(BRIGADIER),
        SPIGOT_WARDEN(BRIGADIER, WARDEN),
        PAPER_WITHOUT_REGISTERED_EVENT(BRIGADIER, TAB_EVENT),
        PAPER_REGISTERED_EVENT(BRIGADIER, REGISTERED_EVENT, TAB_EVENT, WARDEN),
        PAPER_COMMANDS_API(BRIGADIER, REGISTERED_EVENT, TAB_EVENT, WARDEN, COMMANDS, LIFECYCLE_EVENTS);

        private final Set<String> present;

        ServerClasses(String... present) {
            this.present = Set.of(present);
        }

        Set<String> missing() {
            Set<String> missing = new HashSet<>(PAPER_COMMANDS_API.present);
            missing.removeAll(present);
            return missing;
        }
    }

    /** Plugins share no Imperat classes, so this one runs on those of the simulated server and only returns types of the JDK. */
    public static final class Greeter implements Function<Plugin, String>, IntSupplier {

        static final AtomicInteger ASKED = new AtomicInteger();

        public static final class Names implements studio.mevera.imperat.providers.SuggestionProvider<BukkitCommandSource> {

            @Override
            public List<String> provide(SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument) {
                ASKED.incrementAndGet();
                return List.of("alice", "bob");
            }
        }

        @RootCommand({"greet", "hi"})
        public static final class Greet {

            @SubCommand("player")
            public void player(BukkitCommandSource source, @Named("name") @SuggestionProvider(Names.class) String name) {
            }
        }

        /** @return the name of the backend */
        @Override
        public String apply(Plugin plugin) {
            BukkitImperat<BukkitCommandSource> imperat = BukkitImperat.builder(plugin).build();
            imperat.registerCommand(new Greet());
            return imperat.capability().name();
        }

        /** @return how often the suggestions were asked for */
        @Override
        public int getAsInt() {
            return ASKED.get();
        }
    }

    @AfterEach
    void tearDown() {
        LifecycleEventRunnerMock.INSTANCE.reset();
        MockBukkit.unmock();
    }

    /** Modern Paper refuses its backend here, because the plugin is not in its onEnable(). */
    @ParameterizedTest(name = "{0} with the classes of {1}")
    @CsvSource(textBlock = """
            1.8.8-R0.1-SNAPSHOT,    OLD_SPIGOT,             PLAIN_COMMAND_MAP,      false
            1.12.2-R0.1-SNAPSHOT,   OLD_PAPER,              PLAIN_COMMAND_MAP,      false
            1.21.4-R0.1-SNAPSHOT,   SPIGOT_WARDEN,          PLAIN_COMMAND_MAP,      false
            1.20.4-R0.1-SNAPSHOT,   PAPER_REGISTERED_EVENT, PAPER_LEGACY_BRIGADIER, false
            1.20.6-R0.1-SNAPSHOT,   PAPER_COMMANDS_API,     PLAIN_COMMAND_MAP,      true
            1.21.4-R0.1-SNAPSHOT,   PAPER_COMMANDS_API,     PLAIN_COMMAND_MAP,      true
            26.3.build.278-stable,  PAPER_COMMANDS_API,     PLAIN_COMMAND_MAP,      true
            """)
    void answersOnce(String bukkitVersion, ServerClasses classes, BukkitCapability backend, boolean asynchronously) throws Exception {
        assertAnswersOnce(new ServerMock() {
            @Override
            public String getBukkitVersion() {
                return bukkitVersion;
            }
        }, classes, backend, asynchronously);
    }

    /** It looks for the server's classes, which only this mock has. */
    @ParameterizedTest
    @EnumSource(names = {"SPIGOT", "PAPER_WITHOUT_REGISTERED_EVENT"})
    void answersOnceWithCommodore(ServerClasses classes) throws Exception {
        assertAnswersOnce(new CraftServer(), classes, BukkitCapability.COMMODORE_BRIGADIER, false);
    }

    @SuppressWarnings("unchecked")
    private static void assertAnswersOnce(
            ServerMock server, ServerClasses classes, BukkitCapability backend, boolean asynchronously
    ) throws Exception {
        MockBukkit.mock(server);
        PaperCommandsMock.INSTANCE.newDispatcher();
        SimulatedServer simulation = SimulatedServer.without(classes.missing(), List.of("studio.mevera.imperat."));
        Object greeter = simulation.loadClass(Greeter.class.getName()).getConstructor().newInstance();

        assertEquals(backend.name(), ((Function<Plugin, String>) greeter).apply(
                simulation.plugin(LegacyPaperServer.load("Greeter"))));

        CommandSender steve = server.addPlayer("steve");
        IntSupplier asked = (IntSupplier) greeter;
        try (var paper = new PaperTabCompletion(server)) {
            assertEquals(asynchronously, paper.fire(steve, "/greet player ", true).join().isHandled());
            assertEquals(asynchronously ? 1 : 0, asked.getAsInt());

            for (String label : List.of("greet", "hi", "greeter:greet", "greeter:hi")) {
                int before = asked.getAsInt();
                assertEquals(List.of("alice"), paper.request(steve, "/" + label + " player a"), label);
                assertEquals(before + 1, asked.getAsInt(), label);
            }

            // Whoever asks the command itself gets an answer as well, for example the console or another plugin.
            assertEquals(List.of("alice", "bob"), paper.onMainThread(server.getConsoleSender(), "greet player "));
        }
    }

    /** The client completes the tree of this backend, and the server asks the dispatcher for the rest. */
    @Test
    void theModernBackendLeavesTheEventAlone() {
        var server = MockBukkit.mock();
        PaperCommandsMock.INSTANCE.newDispatcher();
        var plugin = MockBukkit.load(ReloadTestPlugin.class);
        var imperat = plugin.getImperat();
        assertEquals(BukkitCapability.MODERN_NATIVE_BRIGADIER, imperat.capability());
        imperat.registerCommand(new Greeter.Greet());

        try (var paper = new PaperTabCompletion(server)) {
            assertFalse(paper.fire(server.addPlayer("steve"), "/greet player ", true).join().isHandled());
        }
        assertEquals(0, PaperTabCompletion.listenersOf(plugin));
    }
}
