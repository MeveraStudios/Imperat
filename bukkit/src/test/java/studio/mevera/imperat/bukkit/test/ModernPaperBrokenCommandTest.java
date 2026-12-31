package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent;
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
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.backend.modern.argument.PaperNativeArgumentType;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.context.CommandContext;

import java.util.List;
import java.util.logging.Level;
import java.util.stream.Stream;

/** One command that cannot be built or registered during Paper's {@code COMMANDS} event. */
class ModernPaperBrokenCommandTest {

    @RootCommand("first")
    public static class First {
        @Execute
        public void run(BukkitCommandSource source) {
        }
    }

    @RootCommand({"fragile", "f"})
    public static class Fragile {
        @Execute
        public void run(BukkitCommandSource source, @Named("gem") Gem gem) {
        }
    }

    @RootCommand("last")
    public static class Last {
        @Execute
        public void run(BukkitCommandSource source) {
        }
    }

    public record Gem(String name) {
    }

    /** Imperat accepts commands with this type. Its failure only shows when the server gets them. */
    private static final class GemArgument extends ArgumentType<BukkitCommandSource, Gem> implements PaperNativeArgumentType {

        private Throwable failure;

        @Override
        public Gem parse(
                @NotNull CommandContext<BukkitCommandSource> context,
                @NotNull Argument<BukkitCommandSource> argument,
                @NotNull Cursor<BukkitCommandSource> cursor
        ) {
            return new Gem("ruby");
        }

        @Override
        public @NotNull com.mojang.brigadier.arguments.ArgumentType<?> nativeType() {
            if (failure instanceof RuntimeException e) {
                throw e;
            }
            if (failure instanceof Error e) {
                throw e;
            }
            return StringArgumentType.word();
        }
    }

    private final GemArgument gem = new GemArgument();
    private PaperServerMock server;
    private BukkitImperat<BukkitCommandSource> imperat;
    private LogRecorder log;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock(new PaperServerMock(new PaperServerMock.ReopenableRegistrar()));
        LifecycleEventRunnerMock.INSTANCE.reset();
        PaperCommandsMock.INSTANCE.newDispatcher();
        imperat = MockBukkit.load(ReloadTestPlugin.class).getImperat();
        imperat.config().registerArgType(Gem.class, gem);
        log = LogRecorder.on(imperat.getPlatform().getLogger());
    }

    @AfterEach
    void tearDown() {
        LifecycleEventRunnerMock.INSTANCE.reset();
        MockBukkit.unmock();
    }

    private void registerAll() {
        imperat.registerCommands(new First(), new Fragile(), new Last());
    }

    private void start() {
        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);
    }

    private void assertOnlyFragileIsMissing() {
        assertNotNull(server.node("first"));
        assertNull(server.node("fragile"));
        assertNull(server.node("f"));
        assertNotNull(server.node("last"), "commands after the broken one");
    }

    private void assertLogged(int index, Throwable failure) {
        var record = log.problems().get(index);
        assertEquals(Level.SEVERE, record.getLevel());
        assertTrue(record.getMessage().contains("'/fragile'"), record.getMessage());
        assertSame(failure, record.getThrown());
    }

    /** What the code behind a command can throw, and what a broken command tree or library ends in. */
    static Stream<Throwable> failures() {
        return Stream.of(
                new IllegalStateException("no gems yet"),
                new NoClassDefFoundError("com/example/Gems"),
                new StackOverflowError(),
                new Error("An operation is not implemented.")
        );
    }

    @ParameterizedTest
    @MethodSource("failures")
    void theOtherCommandsAreRegistered(Throwable failure) {
        registerAll();
        gem.failure = failure;

        assertDoesNotThrow(this::start, "Paper stops the server when a handler throws");

        assertOnlyFragileIsMissing();
        assertEquals(1, log.problems().size());
        assertLogged(0, failure);
    }

    @ParameterizedTest
    @MethodSource("failures")
    void theOtherCommandsSurviveADataReload(Throwable failure) {
        registerAll();
        start();
        assertNotNull(server.node("fragile"));
        gem.failure = failure;

        assertDoesNotThrow(server::finishReload);

        assertOnlyFragileIsMissing();
        assertEquals(1, log.problems().size());
        assertLogged(0, failure);
    }

    @Test
    void everyReloadTriesTheCommandAgain() {
        registerAll();
        var failure = new IllegalStateException("no gems yet");
        gem.failure = failure;
        start();
        server.finishReload();
        assertOnlyFragileIsMissing();
        assertEquals(2, log.problems().size());
        assertLogged(1, failure);

        gem.failure = null;
        server.finishReload();

        assertNotNull(server.node("fragile"));
        assertNotNull(server.node("f"));
        assertEquals(2, log.problems().size());
    }

    @Test
    void aBrokenCommandDoesNotEndLateRegistration() {
        registerAll();
        gem.failure = new IllegalStateException("no gems yet");
        start();

        gem.failure = null;
        imperat.updateCommand(imperat.getCommand("fragile"));

        assertNotNull(server.node("fragile"));
    }

    @Test
    void aLateCommandStillFailsWhereItIsRegistered() {
        start();
        var failure = new IllegalStateException("no gems yet");
        gem.failure = failure;

        assertSame(failure, assertThrows(IllegalStateException.class, () -> imperat.registerCommand(new Fragile())));

        assertNull(imperat.getCommand("fragile"));
        assertEquals(List.of(), log.problems());
    }

    @Test
    void aFailureOfTheVirtualMachineIsNotTakenForABrokenCommand() {
        registerAll();
        var failure = new OutOfMemoryError("Java heap space");
        gem.failure = failure;

        var thrown = assertThrows(RuntimeException.class, this::start, "MockBukkit wraps it, like Paper");

        assertSame(failure, thrown.getCause());
        assertEquals(List.of(), log.problems());
    }
}
