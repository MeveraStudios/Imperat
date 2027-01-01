package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import io.papermc.paper.brigadier.NullCommandSender;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.CustomArgumentType;
import io.papermc.paper.command.brigadier.argument.NativeArgumentProviderMock;
import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.configuration.PluginMeta;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager;
import io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent;
import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.command.brigadier.PaperCommandsMock;
import org.mockbukkit.mockbukkit.plugin.lifecycle.event.LifecycleEventManagerMock;
import org.mockbukkit.mockbukkit.plugin.lifecycle.event.LifecycleEventRunnerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.ImperatBootstrap;
import studio.mevera.imperat.adventure.AdventureProvider;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.backend.capability.BukkitCapability;
import studio.mevera.imperat.backend.modern.argument.PaperBukkitArgumentType;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Logger;

/** Commands that exist before the plugin does, because its Paper bootstrapper registers them. */
class PaperBootstrapTest {

    private static final String NAMESPACE = "bootstrappedplugin:";

    @RootCommand({"warp", "w"})
    public static class Warp {

        private final List<String> calls = new ArrayList<>();

        @SubCommand("to")
        public void to(BukkitCommandSource source, @studio.mevera.imperat.annotations.types.Context Plugin plugin, @Named("amount") int amount) {
            calls.add(plugin.getName() + " " + amount);
        }

        @SubCommand("mode")
        public void mode(BukkitCommandSource source, @Named("mode") GameMode mode) {
            calls.add("mode " + mode);
        }

        @SubCommand("item")
        public void item(BukkitCommandSource source, @Named("item") ItemStack item) {
            calls.add("item " + item.getType());
        }

        @SubCommand("reset")
        @Permission("warp.reset")
        public void reset(BukkitCommandSource source, @Optional @Named("warp") String warp) {
            calls.add("reset " + warp);
        }
    }

    @RootCommand({"home", "h"})
    public static class Home {

        private int calls;

        @Execute
        public void run(BukkitCommandSource source) {
            calls++;
        }
    }

    /** What the bootstrapper passes to the constructor of its plugin. */
    public static class BootstrappedPlugin extends JavaPlugin {

        private final Consumer<Plugin> onEnable;
        private final Consumer<Plugin> onLoad;

        public BootstrappedPlugin(Consumer<Plugin> onEnable, Consumer<Plugin> onLoad) {
            this.onEnable = onEnable;
            this.onLoad = onLoad;
        }

        @Override
        public void onLoad() {
            onLoad.accept(this);
        }

        @Override
        public void onEnable() {
            onEnable.accept(this);
        }
    }

    private static final class Context implements BootstrapContext {

        private final PluginMeta meta = new PluginDescriptionFile("BootstrappedPlugin", "1.0", "Main");
        private boolean bootstrapping = true;
        private final LifecycleEventManager<BootstrapContext> events = new LifecycleEventManagerMock<>(this, () -> bootstrapping);

        @Override
        public @NotNull LifecycleEventManager<BootstrapContext> getLifecycleManager() {
            return events;
        }

        @Override
        public @NotNull PluginMeta getPluginMeta() {
            return meta;
        }

        @Override
        public @NotNull PluginMeta getConfiguration() {
            return meta;
        }

        @Override
        public @NotNull ComponentLogger getLogger() {
            throw new UnsupportedOperationException();
        }

        @Override
        public @NotNull Path getDataDirectory() {
            throw new UnsupportedOperationException();
        }

        @Override
        public @NotNull Path getPluginSource() {
            throw new UnsupportedOperationException();
        }
    }

    private final PaperServerMock.Registrar registrar = new PaperServerMock.ReopenableRegistrar();
    private final Context context = new Context();
    private final Warp warp = new Warp();
    private PaperServerMock server;

    @BeforeEach
    void setUp() {
        LifecycleEventRunnerMock.INSTANCE.reset();
        PaperCommandsMock.INSTANCE.newDispatcher();
        assertNull(Bukkit.getServer(), "bootstrappers run before the server exists");
        NativeArgumentProviderMock.withoutRegistries = true;
    }

    @AfterEach
    void tearDown() {
        NativeArgumentProviderMock.withoutRegistries = false;
        LifecycleEventRunnerMock.INSTANCE.reset();
        MockBukkit.unmock();
    }

    private BukkitImperat<BukkitCommandSource> bootstrap() {
        var imperat = ImperatBootstrap.builder(context).build();
        imperat.registerCommand(warp);
        return imperat;
    }

    /** Minecraft loads the data packs, and the commands that their functions use. */
    private void loadData() {
        context.bootstrapping = false;
        NativeArgumentProviderMock.withoutRegistries = false;
        PaperServerMock.fireBootstrapCommandsEvent(registrar, ReloadableRegistrarEvent.Cause.INITIAL);
    }

    private void createServer() {
        var commands = List.copyOf(dispatcher().getRoot().getChildren());
        server = MockBukkit.mock(new PaperServerMock(registrar));
        // MockBukkit starts with a new dispatcher, Paper keeps the one that the data was loaded with.
        commands.forEach(dispatcher().getRoot()::addChild);
    }

    private Plugin enablePlugin(Consumer<Plugin> onEnable) {
        return MockBukkit.load(BootstrappedPlugin.class, onEnable, (Consumer<Plugin>) plugin -> {
        });
    }

    private Plugin start(BukkitImperat<BukkitCommandSource> imperat) {
        loadData();
        createServer();
        Plugin plugin = enablePlugin(imperat::bindPlugin);
        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);
        return plugin;
    }

    private static CommandSourceStack sentBy(CommandSender sender) {
        return (CommandSourceStack) Proxy.newProxyInstance(CommandSourceStack.class.getClassLoader(), new Class<?>[]{CommandSourceStack.class},
                (proxy, method, args) -> method.getName().equals("getSender") ? sender : null);
    }

    private static CommandDispatcher<CommandSourceStack> dispatcher() {
        return PaperCommandsMock.INSTANCE.getDispatcherInternal();
    }

    private void run(String line) throws CommandSyntaxException {
        dispatcher().execute(line, sentBy(server.getConsoleSender()));
    }

    private List<String> complete(String line) {
        var parsed = dispatcher().parse(line, sentBy(server.getConsoleSender()));
        return dispatcher().getCompletionSuggestions(parsed).join().getList().stream().map(Suggestion::getText).toList();
    }

    private static void assertRegistered(String... labels) {
        for (String label : labels) {
            assertNotNull(dispatcher().getRoot().getChild(label), "/" + label);
            assertNotNull(dispatcher().getRoot().getChild(NAMESPACE + label), "/" + NAMESPACE + label);
        }
    }

    private static void assertGone(String... labels) {
        for (String label : labels) {
            assertNull(dispatcher().getRoot().getChild(label), "/" + label);
            assertNull(dispatcher().getRoot().getChild(NAMESPACE + label), "/" + NAMESPACE + label);
        }
    }

    @Test
    void theFirstEventHasTheWholeCommand() {
        var imperat = bootstrap();
        loadData();

        assertEquals(BukkitCapability.MODERN_NATIVE_BRIGADIER, imperat.capability());
        assertRegistered("warp", "w");
        var node = dispatcher().getRoot().getChild("warp");
        assertNotNull(node.getChild("to").getChild("amount"));
        assertNotNull(node.getChild("mode").getChild("mode"));
        assertNotNull(node.getChild("item").getChild("item"));
    }

    /** They are created later there, which nobody should notice. */
    @Test
    void theArgumentTypesAreThoseOfAnyPlugin() {
        var imperat = bootstrap();
        loadData();
        createServer();
        var usual = MockBukkit.load(ReloadTestPlugin.class).getImperat();

        for (Class<?> type : List.of(World.class, GameMode.class, ItemStack.class, NamespacedKey.class, UUID.class, Location.class, Player.class)) {
            var expected = usual.config().getArgumentType(type);
            var actual = imperat.config().getArgumentType(type);
            assertEquals(expected.getClass(), actual.getClass(), type.getName());
            if (expected instanceof PaperBukkitArgumentType<?, ?> expectedNative) {
                assertEquals(expectedNative.nativeType().getClass(), ((PaperBukkitArgumentType<?, ?>) actual).nativeType().getClass());
            }
        }
    }

    /** In a class loader of its own, where nothing has been initialized while there was a server. */
    @Test
    void nothingNeedsAServerUntilThen() throws Exception {
        Class<?> bootstrapper = SimulatedServer.without(Set.of(), List.of("studio.mevera.imperat."))
                                        .loadClass(WithoutServer.class.getName());

        ((Runnable) bootstrapper.getDeclaredConstructor().newInstance()).run();
    }

    public static class WithoutServer implements Runnable {

        @Override
        public void run() {
            var bootstrap = new PaperBootstrapTest();
            var imperat = bootstrap.bootstrap();
            imperat.registerCommand(new Home());
            imperat.unregisterCommand("home");
            bootstrap.loadData();
            assertRegistered("warp", "w");
            assertGone("home", "h");
            imperat.unregisterAllCommands();
            assertNull(Bukkit.getServer());
        }
    }

    /** Functions are read with the first event, and the line has to fit. Nobody runs it yet. */
    @ParameterizedTest
    @ValueSource(strings = {"warp to 5", "warp reset", "warp reset spawn"})
    void aFunctionOfADataPackCanUseTheCommand(String line) {
        bootstrap();
        loadData();

        var parsed = dispatcher().parse(line, sentBy(NullCommandSender.INSTANCE));

        assertTrue(parsed.getExceptions().isEmpty(), () -> parsed.getExceptions().toString());
        assertTrue(!parsed.getReader().canRead() && parsed.getContext().getCommand() != null);
    }

    @Test
    void theCommandRunsOnceThePluginIsEnabled() throws CommandSyntaxException {
        start(bootstrap());

        run("warp to 5");
        run("w to 6");
        run(NAMESPACE + "w mode creative");
        run("warp item minecraft:stone");

        assertEquals(List.of("BootstrappedPlugin 5", "BootstrappedPlugin 6", "mode CREATIVE", "item STONE"), warp.calls);
        assertSame(server.getPluginManager().getPlugin("BootstrappedPlugin"), Bukkit.getPluginManager().getPlugin("BootstrappedPlugin"));
    }

    @Test
    void theCommandCompletes() {
        start(bootstrap());

        assertEquals(List.of("item", "mode", "reset", "to"), complete("warp "));
        assertEquals(List.of("spectator", "survival"), complete("warp mode s"));
        assertEquals(List.of("minecraft:stone"), complete("w item m"));
    }

    @Test
    void theCommandFailsWithAReasonBeforeThePluginIsEnabled() {
        var imperat = bootstrap();
        loadData();
        createServer();

        var refusal = assertThrows(CommandSyntaxException.class, () -> run("warp to 5"));
        assertTrue(refusal.getMessage().contains("/warp"), refusal.getMessage());
        assertTrue(refusal.getMessage().contains("'BootstrappedPlugin' is not enabled"), refusal.getMessage());

        enablePlugin(plugin -> assertThrows(CommandSyntaxException.class, () -> run("warp to 5"), "not ready yet"));
        assertThrows(CommandSyntaxException.class, () -> run("warp to 5"));
        assertEquals(List.of(), warp.calls);
        assertThrows(IllegalStateException.class, imperat::getPlatform);
    }

    @Test
    void aPluginThatForgotToBindItselfIsTold() {
        bootstrap();
        loadData();
        createServer();
        var log = LogRecorder.on(Logger.getLogger("BootstrappedPlugin"));
        assertThrows(CommandSyntaxException.class, () -> run("warp to 5"));
        assertEquals(List.of(), log.problems(), "the plugin may still do it");

        enablePlugin(plugin -> {
        });
        assertThrows(CommandSyntaxException.class, () -> run("warp to 5"));

        assertEquals(1, log.problems().size());
        assertTrue(log.problems().getFirst().getMessage().contains("bindPlugin(this)"), log.problems().getFirst().getMessage());
    }

    @Test
    void theCommandSurvivesDataReloads() throws CommandSyntaxException {
        start(bootstrap());

        for (int reload = 1; reload <= 2; reload++) {
            server.reloadData();
            assertRegistered("warp", "w");
            run("warp to " + reload);
        }

        assertEquals(List.of("BootstrappedPlugin 1", "BootstrappedPlugin 2"), warp.calls);
    }

    /** The functions of the data packs were read with the first nodes. */
    @Test
    void theEventOfThePluginsKeepsTheNodes() {
        var imperat = bootstrap();
        loadData();
        var node = dispatcher().getRoot().getChild("warp");

        createServer();
        enablePlugin(imperat::bindPlugin);
        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);

        assertSame(node, server.node("warp"));
    }

    @Test
    void commandsOfThePluginAreAdded() throws CommandSyntaxException {
        var imperat = bootstrap();
        var home = new Home();
        loadData();
        createServer();
        enablePlugin(plugin -> {
            imperat.registerCommand(home);
            imperat.bindPlugin(plugin);
        });
        assertGone("home", "h");

        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);
        assertRegistered("home", "h");
        run("home");

        server.reloadData();
        assertRegistered("home", "h", "warp", "w");
        run("home");
        assertEquals(2, home.calls);
    }

    @Test
    void commandsComeAndGoWhileTheServerRuns() throws CommandSyntaxException {
        var imperat = bootstrap();
        start(imperat);
        var home = new Home();

        imperat.registerCommand(home);
        assertRegistered("home", "h");
        run("home");
        assertEquals(1, home.calls);

        imperat.unregisterCommand("warp");
        assertGone("warp", "w");

        server.reloadData();
        assertRegistered("home", "h");
        assertGone("warp", "w");
    }

    @Test
    void aCommandUnregisteredBeforeThePluginIsBoundDoesNotStay() {
        var imperat = bootstrap();
        loadData();
        createServer();
        enablePlugin(plugin -> {
            imperat.unregisterCommand("warp");
            imperat.registerCommand(new Home());
            imperat.bindPlugin(plugin);
        });

        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);

        assertGone("warp", "w");
        assertRegistered("home", "h");
    }

    /** One of a command that took the place of another is not the other's to lose. */
    @Test
    void aCommandCanBeReplacedBeforeThePluginIsBound() throws CommandSyntaxException {
        var imperat = bootstrap();
        loadData();
        createServer();
        var replacement = new Warp();
        enablePlugin(plugin -> {
            imperat.unregisterCommand("warp");
            imperat.registerCommand(replacement);
            imperat.bindPlugin(plugin);
        });
        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);

        run("warp to 1");
        run("w to 2");

        assertEquals(List.of("BootstrappedPlugin 1", "BootstrappedPlugin 2"), replacement.calls);
        assertEquals(List.of(), warp.calls);
    }

    public static class CreateTown {

        static final List<String> CALLS = new ArrayList<>();

        @PathwayCommand("town create <name>")
        public void create(BukkitCommandSource source, @Named("name") String name) {
            CALLS.add("create " + name);
        }
    }

    public static class DeleteTown {

        @PathwayCommand("town delete <name>")
        public void delete(BukkitCommandSource source, @Named("name") String name) {
            CreateTown.CALLS.add("delete " + name);
        }
    }

    /** What needs the services of the plugin has to wait for it, and may belong to a command that does not. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void thePluginCanExtendACommand(boolean afterBinding) throws CommandSyntaxException {
        CreateTown.CALLS.clear();
        var imperat = bootstrap();
        imperat.registerCommand(new CreateTown());
        loadData();
        var unchanged = dispatcher().getRoot().getChild("warp");
        createServer();
        enablePlugin(plugin -> {
            if (afterBinding) {
                imperat.bindPlugin(plugin);
                imperat.registerCommand(new DeleteTown());
            } else {
                imperat.registerCommand(new DeleteTown());
                imperat.bindPlugin(plugin);
            }
        });
        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);

        run("town create x");
        run("town delete x");
        run(NAMESPACE + "town delete y");
        server.reloadData();
        run("town delete z");

        assertEquals(List.of("create x", "delete x", "delete y", "delete z"), CreateTown.CALLS);
        assertNotSame(unchanged, server.node("warp"), "the data reload starts with an empty tree");
    }

    /** With every label: Paper does not replace an alias that the plugin already has. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void thePluginCanUpdateACommand(boolean afterBinding) {
        var imperat = bootstrap();
        imperat.registerCommand(new Home());
        loadData();
        var unchanged = dispatcher().getRoot().getChild("home");
        createServer();
        enablePlugin(plugin -> {
            if (afterBinding) {
                imperat.bindPlugin(plugin);
            }
            imperat.getCommand("warp").addAliases("journey");
            extend(imperat, "warp", "late");
            if (!afterBinding) {
                imperat.bindPlugin(plugin);
            }
        });
        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);

        assertRegistered("warp", "w", "journey", "home", "h");
        for (String label : List.of("warp", "w", "journey", NAMESPACE + "warp", NAMESPACE + "w")) {
            assertNotNull(server.node(label).getChild("late"), "/" + label);
            assertNotNull(server.node(label).getChild("to"), "/" + label);
        }
        assertSame(unchanged, server.node("home"));
    }

    /** The first event of a data reload comes before the tree is in use, the second one after that. */
    @Test
    void aCommandCanBeUpdatedDuringADataReload() {
        var imperat = bootstrap();
        start(imperat);

        PaperServerMock.fireBootstrapCommandsEvent(registrar, ReloadableRegistrarEvent.Cause.RELOAD);
        registrar.invalidate();
        extend(imperat, "warp", "late");
        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.RELOAD);

        assertNotNull(server.node("warp").getChild("late"));
        assertNotNull(server.node("w").getChild("late"));
    }

    @Test
    void anUpdatedCommandCanStillBeUnregistered() {
        var imperat = bootstrap();
        loadData();
        createServer();
        enablePlugin(plugin -> {
            extend(imperat, "warp", "late");
            imperat.unregisterCommand("warp");
            imperat.bindPlugin(plugin);
        });

        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);

        assertGone("warp", "w");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void theSameCommandCanBeRemovedAndAddedAgain(boolean afterBinding) {
        var imperat = bootstrap();
        loadData();
        createServer();
        enablePlugin(plugin -> {
            if (afterBinding) {
                imperat.bindPlugin(plugin);
            }
            var command = imperat.getCommand("warp");
            imperat.unregisterCommand("warp");
            addSubCommand(imperat, command, "late");
            imperat.registerSimpleCommand(command);
            if (!afterBinding) {
                imperat.bindPlugin(plugin);
            }
        });

        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);

        assertRegistered("warp", "w");
        assertNotNull(server.node("warp").getChild("late"));
        assertNotNull(server.node("w").getChild("late"));
    }

    private static void extend(BukkitImperat<BukkitCommandSource> imperat, String name, String subCommand) {
        var command = imperat.getCommand(name);
        addSubCommand(imperat, command, subCommand);
        imperat.updateCommand(command);
    }

    private static void addSubCommand(BukkitImperat<BukkitCommandSource> imperat, Command<BukkitCommandSource> command, String name) {
        command.addSubCommand(Command.create(imperat, name).pathway(CommandPathway.<BukkitCommandSource>builder().execute((source, context) -> {
        })).build(), "");
    }

    @Test
    void aSenderForNobodyNeedsTheServer() {
        var refusal = assertThrows(IllegalStateException.class, bootstrap()::createDummySender);

        assertTrue(refusal.getMessage().contains("no server yet"), refusal.getMessage());
    }

    @Test
    void theCommandsGoWithThePlugin() {
        var plugin = start(bootstrap());

        server.getPluginManager().callEvent(new PluginDisableEvent(plugin));
        assertGone("warp", "w");

        server.reloadData();
        assertGone("warp", "w");
    }

    @Test
    void onlyTheEnabledPluginOfTheBootstrapperCanBeBound() {
        var imperat = bootstrap();
        loadData();
        createServer();

        var other = MockBukkit.createMockPlugin("Other");
        var refusal = assertThrows(IllegalArgumentException.class, () -> imperat.bindPlugin(other));
        assertTrue(refusal.getMessage().contains("'BootstrappedPlugin'") && refusal.getMessage().contains("'Other'"), refusal.getMessage());

        List<Throwable> inOnLoad = new ArrayList<>();
        Plugin plugin = MockBukkit.load(BootstrappedPlugin.class, (Consumer<Plugin>) imperat::bindPlugin,
                (Consumer<Plugin>) loading -> inOnLoad.add(assertThrows(IllegalPluginAccessException.class, () -> imperat.bindPlugin(loading))));

        assertTrue(inOnLoad.getFirst().getMessage().contains("onEnable()"), inOnLoad.getFirst().getMessage());
        assertSame(plugin, imperat.getPlatform());
        assertThrows(IllegalStateException.class, () -> imperat.bindPlugin(plugin), "twice");
    }

    @Test
    void bindingAfterOnEnableIsTooLate() {
        var imperat = bootstrap();
        loadData();
        createServer();
        var plugin = enablePlugin(enabled -> {
        });

        var refusal = assertThrows(IllegalStateException.class, () -> imperat.bindPlugin(plugin));

        assertTrue(refusal.getMessage().contains("onEnable()"), refusal.getMessage());
        assertThrows(IllegalStateException.class, imperat::getPlatform);
    }

    @Test
    void anInstanceOfAPluginCannotBeBoundAgain() {
        createServer();
        var imperat = MockBukkit.load(ReloadTestPlugin.class).getImperat();

        var refusal = assertThrows(IllegalStateException.class, () -> imperat.bindPlugin(imperat.getPlatform()));

        assertTrue(refusal.getMessage().contains("'ReloadTestPlugin'"), refusal.getMessage());
    }

    @Test
    void bootstrappingOnlyWorksInTheBootstrapper() {
        context.bootstrapping = false;

        var refusal = assertThrows(IllegalStateException.class, () -> ImperatBootstrap.builder(context).build());

        assertTrue(refusal.getMessage().contains("bootstrap("), refusal.getMessage());
    }

    @RootCommand("reward")
    public static class Reward {

        @Execute
        public void run(BukkitCommandSource source, @Named("prize") TimeUnit prize) {
        }
    }

    @Test
    void aBrigadierTypeOfThePluginMayNeedTheRegistries() {
        ImperatBootstrap.builder(context).brigadierType(TimeUnit.class, argument -> ArgumentTypes.itemStack()).build().registerCommand(new Reward());
        loadData();

        var prize = (ArgumentCommandNode<?, ?>) dispatcher().getRoot().getChild("reward").getChild("prize");
        assertSame(ArgumentTypes.itemStack().getClass(), ((CustomArgumentType<?, ?>) prize.getType()).getNativeType().getClass());
    }

    public static class Traveller extends BukkitCommandSource {

        Traveller(BukkitCommandSource source) {
            super(source.origin(), source.getProvider(), source.stack());
        }
    }

    @RootCommand("travel")
    public static class Travel {

        private final List<Traveller> travellers = new ArrayList<>();

        @Execute
        public void run(Traveller traveller) {
            travellers.add(traveller);
        }
    }

    @Test
    void theSourceTypeCanBeChosen() throws CommandSyntaxException {
        var travel = new Travel();
        var imperat = ImperatBootstrap.builder(context, Traveller.class, Traveller::new).build();
        imperat.registerCommand(travel);
        loadData();
        createServer();
        enablePlugin(imperat::bindPlugin);

        run("travel");

        assertInstanceOf(Traveller.class, travel.travellers.getFirst());
        assertInstanceOf(AdventureProvider.class, travel.travellers.getFirst().getProvider());
    }
}
