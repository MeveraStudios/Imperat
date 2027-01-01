package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.Bukkit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.SuggestionContext;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/** The setting applies to the command map and to Brigadier, whose nodes ask the providers themselves. */
@Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class BukkitSuggestionExecutorTest {

    private static final List<Thread> ASKED_ON = new CopyOnWriteArrayList<>();

    public static final class Colors implements studio.mevera.imperat.providers.SuggestionProvider<BukkitCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument) {
            ASKED_ON.add(Thread.currentThread());
            return List.of("red", "blue");
        }
    }

    @RootCommand("paint")
    public static final class PaintCommand {

        @Execute
        public void run(BukkitCommandSource source, @Named("color") @SuggestionProvider(Colors.class) String color) {
        }
    }

    private final List<Throwable> printed = new CopyOnWriteArrayList<>();
    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        var server = MockBukkit.mock();
        ASKED_ON.clear();
        imperat = BukkitImperat.builder(MockBukkit.createMockPlugin()).throwablePrinter(printed::add).build();
        imperat.registerCommand(new PaintCommand());
        player = server.addPlayer();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void brigadierNodesAskOnTheCallingThread() {
        imperat.config().setSuggestionExecutor(Runnable::run);

        var suggestions = new BrigadierHarness(imperat, "paint").suggestAsync(player, "paint ");

        assertTrue(suggestions.isDone());
        assertEquals(List.of("blue", "red"), suggestions.join());
        assertEquals(List.of(Thread.currentThread()), ASKED_ON);
    }

    @Test
    void brigadierNodesWaitForTheExecutor() {
        Queue<Runnable> tasks = new ArrayDeque<>();
        imperat.config().setSuggestionExecutor(tasks::add);

        var suggestions = new BrigadierHarness(imperat, "paint").suggestAsync(player, "paint r");

        assertFalse(suggestions.isDone());
        assertEquals(1, tasks.size());
        tasks.remove().run();
        assertEquals(List.of("red"), suggestions.join());
    }

    @Test
    void theCommandMapAsksOnTheCallingThread() {
        imperat.config().setSuggestionExecutor(Runnable::run);

        assertEquals(List.of("red"), Bukkit.getCommandMap().tabComplete(player, "paint r"));
        assertEquals(List.of(Thread.currentThread()), ASKED_ON);
    }

    @Test
    void anExecutorThatIsShutDownSuggestsNothingAndIsReportedOnce() {
        var executor = Executors.newSingleThreadExecutor();
        executor.shutdown();
        imperat.config().setSuggestionExecutor(executor);

        assertEquals(List.of(), Bukkit.getCommandMap().tabComplete(player, "paint r"));
        assertRejectedOnce();

        printed.clear();
        assertEquals(List.of(), new BrigadierHarness(imperat, "paint").suggestAsync(player, "paint r").join());
        assertRejectedOnce();
    }

    private void assertRejectedOnce() {
        assertEquals(1, printed.size());
        Throwable error = printed.getFirst();
        assertTrue(error instanceof RejectedExecutionException || error.getCause() instanceof RejectedExecutionException, error::toString);
    }
}
