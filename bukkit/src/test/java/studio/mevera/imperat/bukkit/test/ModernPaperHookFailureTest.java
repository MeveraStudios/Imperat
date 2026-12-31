package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.suggestion.Suggestion;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.command.defaults.BukkitCommand;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.command.brigadier.PaperCommandsMock;
import org.mockbukkit.mockbukkit.plugin.lifecycle.event.LifecycleEventRunnerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.InternalBukkitCommand;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.backend.capability.BukkitCapability;
import studio.mevera.imperat.backend.capability.CapabilityUnavailableException;
import studio.mevera.imperat.backend.capability.impl.ModernPaperRegistration;
import studio.mevera.imperat.backend.modern.argument.PaperNativeArgumentType;
import studio.mevera.imperat.selector.TargetSelector;
import studio.mevera.imperat.type.TargetSelectorArgument;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.stream.Stream;

/** Paper does not let a plugin hook its {@code COMMANDS} event. */
class ModernPaperHookFailureTest {

    @RootCommand({"shop", "store"})
    public static class Shop {

        private final List<String> calls = new ArrayList<>();

        @SubCommand("buy")
        public void buy(BukkitCommandSource source, @Named("amount") int amount) {
            calls.add("buy " + amount);
        }

        @SubCommand("visit")
        public void visit(BukkitCommandSource source, @Named("world") World world) {
            calls.add("visit " + world.getName());
        }
    }

    /** Paper has the argument types of these parameters, and the command map backend does not. */
    @RootCommand("kit")
    public static class Kit {

        private final List<String> calls = new ArrayList<>();

        @SubCommand("mode")
        public void mode(BukkitCommandSource source, @Named("mode") GameMode mode) {
            calls.add("mode " + mode);
        }

        @SubCommand("item")
        public void item(BukkitCommandSource source, @Named("item") ItemStack item) {
            calls.add("item " + item.getType());
        }

        @SubCommand("key")
        public void key(BukkitCommandSource source, @Named("key") NamespacedKey key) {
            calls.add("key " + key);
        }
    }

    /** Builds Imperat at every point of its life, and remembers what came out. */
    public static class EagerPlugin extends JavaPlugin {

        private Object inConstructor = attempt();
        private Object inOnLoad;
        private Object inOnEnable;
        private Object inOnDisable;
        private LogRecorder log;

        private Object attempt() {
            try {
                return BukkitImperat.builder(this).build();
            } catch (Throwable e) {
                return e;
            }
        }

        @Override
        public void onLoad() {
            inOnLoad = attempt();
        }

        @Override
        public void onEnable() {
            log = LogRecorder.on(getLogger());
            inOnEnable = attempt();
        }

        @Override
        public void onDisable() {
            inOnDisable = attempt();
        }
    }

    private PaperServerMock server;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock(new PaperServerMock(new PaperServerMock.ReopenableRegistrar()));
        LifecycleEventRunnerMock.INSTANCE.reset();
        PaperCommandsMock.INSTANCE.newDispatcher();
    }

    @AfterEach
    void tearDown() {
        LifecycleEventRunnerMock.INSTANCE.reset();
        MockBukkit.unmock();
    }

    private static void assertCommandMapInstead(BukkitImperat<?> imperat, LogRecorder log, Throwable cause) {
        assertEquals(BukkitCapability.PLAIN_COMMAND_MAP, imperat.capability());
        assertEquals(1, log.problems().size());
        var warning = log.problems().getFirst();
        assertEquals(Level.WARNING, warning.getLevel());
        assertTrue(warning.getMessage().contains("'" + imperat.getPlatform().getName() + "'"), warning.getMessage());
        if (cause != null) {
            assertSame(cause, warning.getThrown());
        }
    }

    @Test
    void onEnableIsTheRightTime() {
        var plugin = MockBukkit.load(EagerPlugin.class);

        var imperat = assertInstanceOf(BukkitImperat.class, plugin.inOnEnable);
        assertEquals(BukkitCapability.MODERN_NATIVE_BRIGADIER, imperat.capability());
        assertEquals(List.of(), plugin.log.problems());
    }

    @Test
    void aPluginThatIsNotEnabledIsToldSo() {
        var plugin = MockBukkit.load(EagerPlugin.class);
        server.getPluginManager().disablePlugin(plugin);

        for (Object result : List.of(plugin.inConstructor, plugin.inOnLoad, plugin.inOnDisable)) {
            var refusal = assertInstanceOf(IllegalPluginAccessException.class, result);
            assertTrue(refusal.getMessage().contains("'" + plugin.getName() + "'"), refusal.getMessage());
            assertTrue(refusal.getMessage().contains("onEnable()"), refusal.getMessage());
        }
    }

    @Test
    void afterOnEnableTheCommandsGoToTheCommandMap() {
        var plugin = MockBukkit.createMockPlugin("Late");
        var log = LogRecorder.on(plugin.getLogger());

        var imperat = BukkitImperat.builder(plugin).build();

        assertCommandMapInstead(imperat, log, null);
        var warning = log.problems().getFirst();
        assertInstanceOf(IllegalStateException.class, warning.getThrown(), "what Paper said");
        assertTrue(warning.getMessage().contains("onEnable()"), warning.getMessage());

        var shop = new Shop();
        imperat.registerCommand(shop);
        for (String label : List.of("shop", "store", "late:shop", "late:store")) {
            assertTrue(server.dispatchCommand(server.getConsoleSender(), label + " buy 3"), label);
        }
        assertEquals(List.of("buy 3", "buy 3", "buy 3", "buy 3"), shop.calls);
    }

    @Test
    void theCommandMapCompletesTheArguments() {
        var imperat = BukkitImperat.builder(MockBukkit.createMockPlugin("Late")).build();
        imperat.registerCommand(new Shop());
        server.addSimpleWorld("market");

        assertEquals(List.of("buy", "visit"), completionsOf("shop ", server.getConsoleSender()));
        assertEquals(List.of("market"), completionsOf("shop visit ", server.getConsoleSender()));
    }

    /** Paper's types only complete through Brigadier, which the command map does not use. */
    @Test
    void theCommandMapPrefersItsOwnArgumentTypes() {
        var late = BukkitImperat.builder(MockBukkit.createMockPlugin("Late")).build();
        var onTime = MockBukkit.load(ReloadTestPlugin.class).getImperat();

        assertInstanceOf(PaperNativeArgumentType.class, onTime.config().getArgumentType(TargetSelector.class));
        assertEquals(TargetSelectorArgument.class, late.config().getArgumentType(TargetSelector.class).getClass());
    }

    /** The owner of the name may be a command of another plugin. */
    @Test
    void theWarningSaysHowToRunACommandWhoseNameIsTaken() {
        server.getCommandMap().register("other", new BukkitCommand("shop") {
            @Override
            public boolean execute(@NotNull CommandSender sender, @NotNull String label, String @NotNull [] args) {
                return true;
            }
        });
        var plugin = MockBukkit.createMockPlugin("Late");
        var log = LogRecorder.on(plugin.getLogger());
        var imperat = BukkitImperat.builder(plugin).build();
        var shop = new Shop();
        imperat.registerCommand(shop);

        server.dispatchCommand(server.getConsoleSender(), "shop buy 1");
        assertEquals(List.of(), shop.calls);
        server.dispatchCommand(server.getConsoleSender(), "late:shop buy 2");
        assertEquals(List.of("buy 2"), shop.calls);
        assertTrue(log.problems().getFirst().getMessage().contains("'/late:<command>'"), log.problems().getFirst().getMessage());
    }

    @Test
    void theCommandMapTakesTheArgumentTypesThatOnlyPaperHas() {
        var imperat = BukkitImperat.builder(MockBukkit.createMockPlugin("Late")).build();
        var kit = new Kit();
        imperat.registerCommand(kit);

        for (String line : List.of("kit mode creative", "kit item minecraft:stone", "kit key late:starter")) {
            server.dispatchCommand(server.getConsoleSender(), line);
        }

        assertEquals(List.of("mode CREATIVE", "item STONE", "key late:starter"), kit.calls);
    }

    @Test
    void theCommandMapCompletesGameModes() {
        BukkitImperat.builder(MockBukkit.createMockPlugin("Late")).build().registerCommand(new Kit());
        var steve = server.addPlayer("steve");

        assertEquals(List.of("adventure", "creative", "spectator", "survival"), completionsOf("kit mode ", steve));
        assertEquals(List.of("spectator", "survival"), completionsOf("kit mode s", steve));
    }

    @Test
    void theCommandMapDoesNotOfferPlayersForItemsAndKeys() {
        BukkitImperat.builder(MockBukkit.createMockPlugin("Late")).build().registerCommand(new Kit());
        var steve = server.addPlayer("steve");

        assertEquals(List.of(), completionsOf("kit item s", steve));
        assertEquals(List.of(), completionsOf("kit key s", steve));
    }

    private List<String> completionsOf(String line, CommandSender sender) {
        return server.getCommandMap().tabComplete(sender, line).stream().sorted().toList();
    }

    @Test
    void onTimePaperCompletesItsArgumentTypes() {
        MockBukkit.load(ReloadTestPlugin.class).getImperat().registerCommand(new Kit());
        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);
        var console = (CommandSourceStack) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{CommandSourceStack.class},
                (proxy, method, args) -> method.getName().equals("getSender") ? server.getConsoleSender() : null);
        var dispatcher = PaperCommandsMock.INSTANCE.getDispatcherInternal();

        Function<String, List<String>> completions = line -> dispatcher.getCompletionSuggestions(dispatcher.parse(line, console))
                                                                     .join().getList().stream().map(Suggestion::getText).toList();

        assertEquals(List.of("spectator", "survival"), completions.apply("kit mode s"));
        assertEquals(List.of("minecraft:stone"), completions.apply("kit item m"));
        assertEquals(List.of(), completions.apply("kit key m"));
    }

    @Test
    void theCommandMapLosesTheCommandsWithThePlugin() {
        var plugin = MockBukkit.createMockPlugin("Late");
        var imperat = BukkitImperat.builder(plugin).build();
        imperat.registerCommand(new Shop());
        assertInstanceOf(InternalBukkitCommand.class, server.getCommandMap().getCommand("shop"));

        server.getPluginManager().callEvent(new PluginDisableEvent(plugin));

        for (String label : List.of("shop", "store", "late:shop", "late:store")) {
            assertNull(server.node(label), label);
        }
    }

    /** What older MockBukkit versions and servers with another API answer. */
    static Stream<Throwable> apiMismatches() {
        return Stream.of(
                new UnsupportedOperationException(),
                new NoSuchMethodError("getLifecycleManager"),
                new ExceptionInInitializerError(new IllegalStateException("no provider"))
        );
    }

    @ParameterizedTest
    @MethodSource("apiMismatches")
    void aServerWithAnotherApiGetsTheCommandsInItsCommandMap(Throwable mismatch) {
        var plugin = pluginWhoseLifecycleManagerThrows(mismatch);
        var log = LogRecorder.on(plugin.getLogger());

        var imperat = BukkitImperat.builder(plugin).build();

        assertCommandMapInstead(imperat, log, mismatch);
        assertTrue(log.problems().getFirst().getMessage().contains(mismatch.toString()), log.problems().getFirst().getMessage());
        var shop = new Shop();
        imperat.registerCommand(shop);
        server.dispatchCommand(server.getConsoleSender(), "shop buy 1");
        assertEquals(List.of("buy 1"), shop.calls);
    }

    @Test
    void theBackendItselfReportsThePluginAndTheCause() {
        var imperat = MockBukkit.load(ReloadTestPlugin.class).getImperat();
        var mismatch = new UnsupportedOperationException();
        var plugin = pluginWhoseLifecycleManagerThrows(mismatch);

        var thrown = assertThrows(CapabilityUnavailableException.class,
                () -> new ModernPaperRegistration<BukkitCommandSource>().initialize(plugin, imperat, null));

        assertSame(mismatch, thrown.getCause());
        assertTrue(thrown.getMessage().contains("'" + plugin.getName() + "'"), thrown.getMessage());
    }

    @Test
    void aFailureOfTheVirtualMachineIsPassedOn() {
        var failure = new OutOfMemoryError("Java heap space");
        var plugin = pluginWhoseLifecycleManagerThrows(failure);

        assertSame(failure, assertThrows(OutOfMemoryError.class, () -> BukkitImperat.builder(plugin).build()));
    }

    @Test
    void aFailedHookIsNotLeftBehind() {
        var plugin = MockBukkit.createMockPlugin("Late");
        var imperat = BukkitImperat.builder(plugin).build();
        imperat.registerCommand(new Shop());
        var registered = server.node("shop");

        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);

        assertSame(registered, server.node("shop"));
    }

    private static Plugin pluginWhoseLifecycleManagerThrows(Throwable failure) {
        var real = MockBukkit.createMockPlugin("Foreign");
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(), new Class<?>[]{Plugin.class}, (proxy, method, args) -> {
            if (method.getName().equals("getLifecycleManager")) {
                throw failure;
            }
            try {
                return method.invoke(real, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }
}
