package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.defaults.BukkitCommand;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.brigadier.PaperCommandsMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.backend.capability.BukkitCapability;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.providers.CommandSourceMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** Commands in the command map of a Paper server, which a plugin gets that builds Imperat after its onEnable(). */
@Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class AsyncTabCompletionTest {

    private static final AtomicInteger ASKED = new AtomicInteger();
    private static final AtomicReference<Thread> ASKED_ON = new AtomicReference<>();
    private static Supplier<CompletableFuture<List<String>>> accounts;
    private static Supplier<List<String>> items;

    public static final class Accounts implements studio.mevera.imperat.providers.SuggestionProvider<BukkitCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument) {
            return List.of("blocking");
        }

        @Override
        public CompletableFuture<List<String>> provideAsynchronously(
                SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> parameter
        ) {
            ASKED.incrementAndGet();
            return accounts.get();
        }
    }

    public static final class Items implements studio.mevera.imperat.providers.SuggestionProvider<BukkitCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument) {
            ASKED.incrementAndGet();
            ASKED_ON.set(Thread.currentThread());
            return items.get();
        }
    }

    @RootCommand({"shop", "store"})
    public static final class Shop {

        @SubCommand("buy")
        public void buy(BukkitCommandSource source, @Named("item") @SuggestionProvider(Items.class) String item) {
        }

        @SubCommand("gift")
        public void gift(BukkitCommandSource source, @Named("account") @SuggestionProvider(Accounts.class) String account) {
        }

        @SubCommand("close")
        @Permission("shop.close")
        public void close(BukkitCommandSource source) {
        }
    }

    @RootCommand("vault")
    @Permission("vault.use")
    public static final class Vault {

        @SubCommand("open")
        public void open(BukkitCommandSource source) {
        }
    }

    private ServerMock server;
    private PaperTabCompletion paper;
    private Plugin plugin;
    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock steve;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        PaperCommandsMock.INSTANCE.newDispatcher();
        paper = new PaperTabCompletion(server);
        plugin = MockBukkit.createMockPlugin("Late");
        imperat = BukkitImperat.builder(plugin).build();
        assertEquals(BukkitCapability.PLAIN_COMMAND_MAP, imperat.capability());
        imperat.registerCommands(new Shop(), new Vault());
        steve = server.addPlayer("steve");
        accounts = () -> CompletableFuture.completedFuture(List.of("alice", "bob"));
        items = () -> List.of("apple", "bread");
        ASKED.set(0);
        ASKED_ON.set(null);
    }

    @AfterEach
    void tearDown() {
        paper.close();
        MockBukkit.unmock();
    }

    private void assertLeftToTheServer(CommandSender sender, String line) {
        var event = paper.fire(sender, line, true).join();
        assertFalse(event.isHandled(), line + " " + event.getCompletions());
        assertEquals(0, ASKED.get(), line);
    }

    /** A command block has no slash in front of the command. */
    @ParameterizedTest
    @ValueSource(strings = {"/shop ", "shop ", "/store ", "/late:shop ", "/late:store ", "/SHOP "})
    void completesEveryLabel(String line) {
        var event = paper.fire(steve, line, true).join();

        assertTrue(event.isHandled());
        assertEquals(List.of("buy", "gift"), event.getCompletions().stream().sorted().toList());
        assertEquals(event.getCompletions(), paper.onMainThread(steve, line));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/shop b", "/shop buy ", "/shop buy b", "/shop buy x", "/shop buy  ", "/shop  ", "/shop gift a", "/shop nope "})
    void suggestsTheSameAsTheCommandItself(String line) {
        var event = paper.fire(steve, line, true).join();

        assertTrue(event.isHandled());
        assertEquals(paper.onMainThread(steve, line), event.getCompletions());
    }

    /** Otherwise the server would ask the command again. */
    @Test
    void anAnswerWithoutSuggestionsIsAnAnswer() {
        items = List::of;

        assertEquals(List.of(), paper.request(steve, "/shop buy "));
        assertEquals(1, ASKED.get());
    }

    @Test
    void leavesLabelsAndOtherLinesToTheServer() {
        for (String line : List.of("", "/", "/sh", "/shop", "/late:shop", "/ shop ", "/unknown ", "/execute run shop ")) {
            assertLeftToTheServer(steve, line);
        }
    }

    /** Up to Minecraft 1.12 the client also asks the server to complete chat messages. */
    @Test
    void leavesChatMessagesToTheServer() {
        assertFalse(paper.fire(steve, "shop buy ", false).join().isHandled());
        assertEquals(0, ASKED.get());
    }

    /** Paper completes the console through the commands on the main thread as well, whether the event is handled or not. */
    @Test
    void leavesTheConsoleToTheServer() {
        for (String line : List.of("shop buy ", "/shop buy ")) {
            assertLeftToTheServer(server.getConsoleSender(), line);
        }
        assertEquals(List.of("apple", "bread"), paper.request(server.getConsoleSender(), "shop buy "));
        assertEquals(1, ASKED.get());
    }

    @Test
    void leavesALabelThatBelongsToAnotherPlugin() {
        Command foreign = new BukkitCommand("market") {
            @Override
            public boolean execute(@NotNull CommandSender sender, @NotNull String label, String @NotNull [] args) {
                return true;
            }

            @Override
            public @NotNull List<String> tabComplete(@NotNull CommandSender sender, @NotNull String alias, String @NotNull [] args) {
                return List.of("foreign");
            }
        };
        server.getCommandMap().register("other", foreign);

        @RootCommand("market")
        class Market {

            @SubCommand("visit")
            public void visit(BukkitCommandSource source) {
            }
        }
        imperat.registerCommand(new Market());

        assertLeftToTheServer(steve, "/market ");
        assertLeftToTheServer(steve, "/other:market ");
        assertEquals(List.of("foreign"), paper.request(steve, "/market "));
        assertEquals(List.of("visit"), paper.fire(steve, "/late:market ", true).join().getCompletions());
    }

    @Test
    void twoPluginsAnswerForTheirOwnCommands() {
        @RootCommand("bazaar")
        class Bazaar {

            @SubCommand("leave")
            public void leave(BukkitCommandSource source) {
            }
        }
        BukkitImperat.builder(MockBukkit.createMockPlugin("Second")).build().registerCommand(new Bazaar());

        assertEquals(List.of("leave"), paper.fire(steve, "/bazaar ", true).join().getCompletions());
        assertEquals(List.of("buy", "gift"), paper.fire(steve, "/shop ", true).join().getCompletions().stream().sorted().toList());
    }

    @Test
    void leavesACommandThatIsNoLongerRegistered() {
        imperat.unregisterCommand("shop");

        assertLeftToTheServer(steve, "/shop buy ");
    }

    @Test
    void hidesWhatThePlayerMayNotUse() {
        assertLeftToTheServer(steve, "/vault ");
        assertEquals(List.of(), paper.request(steve, "/vault "));
        assertEquals(List.of(), paper.request(steve, "/shop c"));

        steve.addAttachment(plugin, "vault.use", true);
        steve.addAttachment(plugin, "shop.close", true);

        assertEquals(List.of("open"), paper.fire(steve, "/vault ", true).join().getCompletions());
        assertEquals(List.of("close"), paper.fire(steve, "/shop c", true).join().getCompletions());
    }

    @Test
    void respectsTheAnswerOfAnotherListener() {
        var answer = new AtomicReference<Runnable>();
        var current = new AtomicReference<AsyncTabCompleteEvent>();
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler
            public void onTabComplete(AsyncTabCompleteEvent event) {
                current.set(event);
                answer.get().run();
            }
        }, MockBukkit.createMockPlugin("Other"));

        answer.set(() -> current.get().setCompletions(List.of("other")));
        assertEquals(List.of("other"), paper.fire(steve, "/shop buy ", true).join().getCompletions());
        answer.set(() -> current.get().setHandled(true));
        assertEquals(List.of(), paper.fire(steve, "/shop buy ", true).join().getCompletions());
        answer.set(() -> current.get().setCancelled(true));
        assertEquals(List.of(), paper.fire(steve, "/shop buy ", true).join().getCompletions());
        assertEquals(0, ASKED.get());
    }

    /** The command map waits for it on the main thread, where this would never end. */
    @Test
    void aProviderMayNeedTheMainThread() {
        var players = new CompletableFuture<List<String>>();
        accounts = () -> players;

        var event = paper.fire(steve, "/shop gift ", true);
        assertFalse(event.isDone());
        players.complete(List.of("from-the-main-thread"));

        assertEquals(List.of("from-the-main-thread"), event.join().getCompletions());
    }

    /** Before there was an asynchronous completion, the main thread only waited for the thread that asks. */
    @Test
    void providersRunOnTheSameThreadsAsBefore() {
        paper.onMainThread(steve, "/shop buy ");
        assertNotSame(Thread.currentThread(), ASKED_ON.getAndSet(null));

        paper.fire(steve, "/shop buy ", true).join();
        assertNotSame(Thread.currentThread(), ASKED_ON.get());
        assertFalse(ASKED_ON.get().getName().startsWith("Async Tab Complete"));
    }

    @Test
    void aFailedProviderIsReportedOnce() {
        List<Throwable> reported = new ArrayList<>();
        imperat.config().setErrorHandler(IllegalStateException.class, (error, context) -> reported.add(error));
        var failure = new IllegalStateException("no connection");

        items = () -> {
            throw failure;
        };
        assertEquals(List.of(), paper.request(steve, "/shop buy "));
        assertEquals(List.of(failure), reported);

        accounts = () -> CompletableFuture.failedFuture(failure);
        assertEquals(List.of(), paper.request(steve, "/shop gift "));
        assertEquals(List.of(failure, failure), reported);
        assertEquals(2, ASKED.get());
    }

    /** A source mapper ran on the main thread until now. If it has to, the main thread completes the command as before. */
    @Test
    void aMapperThatNeedsTheMainThreadStillCompletes() {
        Thread main = Thread.currentThread();
        CommandSourceMapper<BukkitCommandSource, BukkitCommandSource> mapper = CommandSourceMapper.wrapping(source -> {
            if (Thread.currentThread() != main) {
                throw new IllegalStateException("not on the main thread");
            }
            return source;
        });
        @RootCommand("mapped")
        class Mapped {

            @SubCommand("item")
            public void item(BukkitCommandSource source, @Named("item") @SuggestionProvider(Items.class) String item) {
            }
        }
        BukkitImperat.builder(MockBukkit.createMockPlugin("Mapper"), BukkitCommandSource.class, mapper).build()
                .registerCommand(new Mapped());

        var event = new AsyncTabCompleteEvent(steve, "/mapped item ", true, null);
        paper.fire(event).exceptionally(error -> event).join();

        assertFalse(event.isHandled());
        assertEquals(List.of("apple", "bread"), paper.onMainThread(steve, "/mapped item "));
        assertEquals(1, ASKED.get());
    }

    @Test
    void stopsWithThePlugin() {
        assertEquals(1, PaperTabCompletion.listenersOf(plugin));

        server.getPluginManager().disablePlugin(plugin);

        assertEquals(0, PaperTabCompletion.listenersOf(plugin));
    }
}
