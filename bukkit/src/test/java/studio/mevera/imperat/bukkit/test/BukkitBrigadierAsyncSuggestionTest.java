package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.backend.modern.argument.PaperNativeArgumentType;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.SuggestionContext;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** The server asks for suggestions on its main thread, so nothing may wait there for an asynchronous provider. */
@Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class BukkitBrigadierAsyncSuggestionTest {

    private static CompletableFuture<List<String>> answer;

    public static final class Accounts implements studio.mevera.imperat.providers.SuggestionProvider<BukkitCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument) {
            return List.of("blocking");
        }

        @Override
        public CompletableFuture<List<String>> provideAsynchronously(
                SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> parameter
        ) {
            return answer;
        }
    }

    @RootCommand("bank")
    public static final class BankCommand {

        @Execute
        public void run(BukkitCommandSource source, @Named("amount") String amount,
                @Flag("to") @SuggestionProvider(Accounts.class) String to) {
        }
    }

    private final List<Throwable> handled = new ArrayList<>();
    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        var server = MockBukkit.mock();
        imperat = MockBukkit.load(TestImperatPlugin.class).getImperat();
        imperat.registerCommand(new BankCommand());
        imperat.config().setErrorHandler(IllegalStateException.class, (error, context) -> handled.add(error));
        player = server.addPlayer();
        answer = new CompletableFuture<>();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @ParameterizedTest
    @ValueSource(strings = {"bank 5 -to ", "bank 5 -to=", "bank -to="})
    void flagValuesDoNotHoldUpTheThreadThatAsks(String line) {
        var suggestions = new BrigadierHarness(imperat, "bank").suggestAsync(player, line);

        assertFalse(suggestions.isDone());
        answer.complete(List.of("alice", "bob"));
        String head = line.endsWith("=") ? "-to=" : "";
        assertEquals(List.of(head + "alice", head + "bob"), suggestions.join());
    }

    /** Brigadier itself never answers when one of the suggestion futures fails, and does not tell anyone. */
    @ParameterizedTest
    @ValueSource(strings = {"bank 5 -to ", "bank 5 -to="})
    void aFailedFlagValueIsReportedAndLeavesTheRest(String line) {
        var failure = new IllegalStateException("database is down");
        var suggestions = new BrigadierHarness(imperat, "bank").suggestAsync(player, line);

        answer.completeExceptionally(failure);

        assertEquals(List.of(), suggestions.join());
        assertFalse(handled.isEmpty());
        handled.forEach(error -> assertSame(failure, error));
    }

    /** What a native type does when the server is asked: it answers later. */
    private static final class NativeType implements ArgumentType<String> {

        private final CompletableFuture<Suggestions> suggestions = new CompletableFuture<>();

        @Override
        public String parse(StringReader reader) {
            return reader.readUnquotedString();
        }

        @Override
        public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
            return suggestions.thenApply(ignored -> builder.suggest("red").suggest("blue").build());
        }
    }

    private SuggestionContext<BukkitCommandSource> contextWithStack() {
        var stack = (CommandSourceStack) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{CommandSourceStack.class}, (proxy, method, args) -> null
        );
        return imperat.config().getContextFactory().createSuggestionContext(
                imperat, new BukkitCommandSource(player, null, stack), imperat.getCommand("bank"), "bank",
                ArgumentInput.parseAutoCompletion("", true)
        );
    }

    @Test
    void nativeSuggestionsAreNotAwaited() {
        var type = new NativeType();
        var provider = ((PaperNativeArgumentType) () -> type).bridgedSuggestionProvider();

        var suggestions = provider.provideAsynchronously(contextWithStack(), null);

        assertFalse(suggestions.isDone());
        type.suggestions.complete(null);
        assertEquals(List.of("blue", "red"), suggestions.join());
        assertEquals(List.of("blue", "red"), provider.provide(contextWithStack(), null));
    }

    @Test
    void aNativeTypeThatFailsSuggestsNothing() {
        var type = new NativeType();
        type.suggestions.completeExceptionally(new IllegalStateException("no permission"));
        var provider = ((PaperNativeArgumentType) () -> type).bridgedSuggestionProvider();

        assertEquals(List.of(), provider.provideAsynchronously(contextWithStack(), null).join());
        assertEquals(List.of(), provider.provide(contextWithStack(), null));
    }
}
