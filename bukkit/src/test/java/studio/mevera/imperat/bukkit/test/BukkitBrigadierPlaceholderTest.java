package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Format;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.backend.modern.ModernPaperBrigadierManager;
import studio.mevera.imperat.bukkit.test.commands.QuadCoord;
import studio.mevera.imperat.bukkit.test.commands.QuadCoordArgumentType;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.SuggestionContext;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * An argument without suggestions shows its format, like {@code <who>}, to tell the player what to type. A client that
 * accepts a suggestion replaces the typed text with it, so the format must be gone once there is any.
 */
@Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class BukkitBrigadierPlaceholderTest {

    private static final IllegalStateException FAILURE = new IllegalStateException("database is down");

    /** What {@link Names} answers. */
    private static Supplier<CompletableFuture<List<String>>> answer;

    public static final class Names implements studio.mevera.imperat.providers.SuggestionProvider<BukkitCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument) {
            throw new AssertionError("answers asynchronously");
        }

        @Override
        public CompletableFuture<List<String>> provideAsynchronously(
                SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> parameter
        ) {
            return answer.get();
        }
    }

    /** Fails right away on the thread that asks for the values of a flag. */
    public static final class Broken implements studio.mevera.imperat.providers.SuggestionProvider<BukkitCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument) {
            throw FAILURE;
        }
    }

    @RootCommand("hint")
    public static final class HintCommand {

        @SubCommand({"plain", "simple"})
        public void plain(BukkitCommandSource source, @Named("who") String who) {
        }

        @SubCommand("names")
        public void names(BukkitCommandSource source, @Named("name") @SuggestionProvider(Names.class) String name) {
        }

        @SubCommand("optional")
        public void optional(BukkitCommandSource source, @Optional @Named("first") Integer first, @Optional @Named("second") String second) {
        }

        @SubCommand("position")
        public void position(BukkitCommandSource source, @Named("where") @Format("<x y z w>") QuadCoord where, @Named("label") String label) {
        }

        @SubCommand("flags")
        public void flags(
                BukkitCommandSource source,
                @Named("who") String who,
                @Flag("reason") String reason,
                @Flag("broken") @SuggestionProvider(Broken.class) String broken
        ) {
        }

        @SubCommand("number")
        public void number(BukkitCommandSource source, @Named("amount") Integer amount) {
        }
    }

    /** The optional text is the node that gets the flags as well. */
    @RootCommand({"say", "shout"})
    public static final class SayCommand {

        @Execute
        public void say(
                BukkitCommandSource source,
                @Switch("silent") boolean silent,
                @Flag("volume") Integer volume,
                @Optional @Named("text") @Greedy String text
        ) {
        }
    }

    /** Because of the text, no node takes the flags in front of the number. */
    @RootCommand("pay")
    public static final class PayCommand {

        @Execute
        public void pay(
                BukkitCommandSource source,
                @Named("amount") Integer amount,
                @Named("note") @Greedy String note,
                @Switch("silent") boolean silent
        ) {
        }
    }

    /** Its argument stands beside a subcommand. */
    @RootCommand("beside")
    public static final class BesideCommand {

        @Execute
        public void run(BukkitCommandSource source, @Named("name") @SuggestionProvider(Names.class) String name) {
        }

        @SubCommand("bobsled")
        public void sub(BukkitCommandSource source) {
        }
    }

    /** Two overloads whose arguments are both asked for the same word. */
    @RootCommand("pair")
    public static final class PairCommand {

        @Execute
        public void name(BukkitCommandSource source, @Named("name") @SuggestionProvider(Names.class) String name) {
        }

        @Execute
        public void number(BukkitCommandSource source, @Named("amount") @Suggest({"5", "50"}) Integer amount) {
        }
    }

    private final List<Throwable> handled = Collections.synchronizedList(new ArrayList<>());
    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        var server = MockBukkit.mock();
        imperat = MockBukkit.load(TestImperatPlugin.class).getImperat();
        imperat.config().registerArgType(QuadCoord.class, new QuadCoordArgumentType());
        imperat.config().setErrorHandler(IllegalStateException.class, (error, context) -> handled.add(error));
        imperat.registerCommands(new HintCommand(), new BesideCommand(), new PairCommand(), new SayCommand(), new PayCommand());
        player = server.addPlayer();
        answer = () -> CompletableFuture.completedFuture(List.of());
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    /** The same for every backend's kind of argument types. */
    private List<String> suggest(String line) {
        String command = line.split(" ")[0];
        var suggestions = new BrigadierHarness(imperat, command).suggest(player, line);
        assertEquals(suggestions, BrigadierHarness.withNativeTypes(imperat, command).suggest(player, line));
        var modernPaper = new BrigadierHarness(new ModernPaperBrigadierManager<>(imperat), imperat, command);
        assertEquals(suggestions, modernPaper.suggest(player, line));
        return suggestions;
    }

    private static void answerWith(String... names) {
        answer = () -> CompletableFuture.completedFuture(Arrays.asList(names));
    }

    static List<Arguments> linesThatStartAValue() {
        return List.of(
                Arguments.of("hint plain ", List.of("<who>")),
                Arguments.of("hint simple ", List.of("<who>")),
                Arguments.of("hint names ", List.of("<name>")),
                Arguments.of("hint number ", List.of("<amount>")),
                Arguments.of("hint optional ", List.of("[first]")),
                Arguments.of("hint optional 1 ", List.of("[second]")),
                Arguments.of("hint position ", List.of("<x y z w>")),
                Arguments.of("hint position 1 ", List.of("<x y z w>")),
                Arguments.of("hint position 1 2 3 ", List.of("<x y z w>")),
                Arguments.of("hint position 1 2 3 4 ", List.of("<label>")),
                Arguments.of("hint flags ", List.of("-broken", "-reason", "<who>")),
                Arguments.of("hint flags -reason late ", List.of("-broken", "<who>")),
                Arguments.of("beside ", List.of("<name>", "bobsled")),
                Arguments.of("pair ", List.of("5", "50", "<name>")),
                Arguments.of("say  ", List.of("-silent", "-volume", "[text...]")),
                Arguments.of("say -silent ", List.of("-volume", "[text...]")),
                Arguments.of("say -volume 5 ", List.of("[text...]")),
                Arguments.of("say -volume=5 ", List.of("-silent", "[text...]"))
        );
    }

    @ParameterizedTest
    @MethodSource("linesThatStartAValue")
    void thePlaceholderIsOfferedBeforeAnythingIsTyped(String line, List<String> expected) {
        assertEquals(expected, suggest(line));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "hint plain b", "hint plain bo", "hint plain -", "hint simple bo", "hint names bo", "hint number 5", "hint number x",
            "hint optional 1", "hint optional 1 b", "hint position 1", "hint position 1 2", "hint position 1 2 3 4", "hint position 1 2 3 4 b",
            "hint flags bo", "hint flags -reason late bo", "beside bx", "pair x",
            "say a", "say a ", "say a b", "say -silent a", "say -silent a ", "say -volume 5 a", "say a -volume 5 ", "say -unknown a "
    })
    void nothingIsOfferedInsteadOfTypedText(String line) {
        assertEquals(List.of(), suggest(line));
    }

    @ParameterizedTest
    @ValueSource(strings = {"hint plain \"", "hint plain \"bo", "hint plain \"bo ", "hint plain \"bo\""})
    void aQuotedValueIsTypedText(String line) {
        assertEquals(List.of(), suggest(line));
    }

    /** The word under the cursor is empty, but it is not the one that the node of the number is asked about. */
    @Test
    void aRejectedValueIsTypedText() {
        assertEquals(List.of(), BrigadierHarness.withNativeTypes(imperat, "hint").suggest(player, "hint number x "));
        assertEquals(List.of(), BrigadierHarness.withNativeTypes(imperat, "hint").suggest(player, "hint optional x "));
    }

    @Test
    void flagsBeforeAValueAreNotPartOfIt() {
        var harness = BrigadierHarness.withNativeTypes(imperat, "pay");

        assertEquals(List.of("<amount>"), harness.suggest(player, "pay -silent "));
        assertEquals(List.of(), harness.suggest(player, "pay -silent x "));
        assertEquals(List.of(), harness.suggest(player, "pay -unknown "));
    }

    /** The value of the flag comes first. */
    @ParameterizedTest
    @ValueSource(strings = {"say -volume ", "say -silent -volume ", "hint flags -reason ", "hint flags -reason=", "hint flags -reason=la"})
    void aFlagValueIsNoPlaceForThePlaceholderOfAnArgument(String line) {
        assertEquals(List.of(), suggest(line));
    }

    @Test
    void otherSuggestionsForTypedTextStay() {
        assertEquals(List.of("bobsled"), suggest("beside bo"));
        assertEquals(List.of("50"), suggest("pair 5"));
        assertEquals(List.of("-broken", "-reason"), suggest("hint flags -"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"hint plain ", "hint position 1 2 ", "beside ", "beside bo", "say -silent ", "say -volume 5 ", "pair 5"})
    void acceptingASuggestionKeepsWhatIsTyped(String line) {
        for (String accepted : new BrigadierHarness(imperat, line.split(" ")[0]).linesAfterSuggestion(player, line)) {
            assertTrue(accepted.startsWith(line), accepted);
        }
    }

    @Test
    void anotherLabelOrExecuteDoesNotMatter() {
        var harness = new BrigadierHarness(imperat, "say").withLabel("shout", "say").withExecute();

        assertEquals(List.of("-volume", "[text...]"), harness.suggest(player, "shout -silent "));
        assertTrue(harness.suggest(player, "execute run say -silent ").contains("[text...]"));
        assertEquals(List.of(), harness.suggest(player, "execute run say -silent a"));
    }

    @Test
    void suggestionsAreFilteredByTheTypedPrefix() {
        answerWith("Bob", "alice");

        assertEquals(List.of("alice", "Bob"), suggest("hint names "));
        assertEquals(List.of("Bob"), suggest("hint names bO"));
        assertEquals(List.of(), suggest("hint names x"));
    }

    @Test
    void nullAndEmptySuggestionsAreIgnored() {
        answerWith(null, "", "bob");

        assertEquals(List.of("bob"), suggest("hint names "));
        assertEquals(List.of("bob"), suggest("hint names b"));
        assertEquals(List.of(), suggest("hint names x"));

        answerWith(null, "");

        assertEquals(List.of("<name>"), suggest("hint names "));
        assertEquals(List.of(), suggest("hint names b"));
    }

    @Test
    void aProviderMayAnswerNull() {
        answer = () -> CompletableFuture.completedFuture(null);
        assertEquals(List.of("<name>", "bobsled"), suggest("beside "));
        assertEquals(List.of("bobsled"), suggest("beside b"));

        answer = () -> null;
        assertEquals(List.of("<name>", "bobsled"), suggest("beside "));
        assertEquals(List.of("bobsled"), suggest("beside b"));
        assertEquals(List.of(), handled);
    }

    static List<Supplier<CompletableFuture<List<String>>>> failures() {
        return List.of(
                () -> CompletableFuture.failedFuture(FAILURE),
                () -> CompletableFuture.supplyAsync(() -> {
                    throw FAILURE;
                }),
                () -> {
                    throw FAILURE;
                }
        );
    }

    /** Brigadier never answers when one of the suggestion futures fails, and does not tell anyone. */
    @ParameterizedTest
    @MethodSource("failures")
    void aFailedProviderIsReportedAndLeavesTheOtherSuggestions(Supplier<CompletableFuture<List<String>>> failure) {
        answer = failure;

        assertEquals(List.of("bobsled"), new BrigadierHarness(imperat, "beside").suggest(player, "beside b"));
        assertEquals(List.of(FAILURE), handled);
        assertEquals(List.of("5", "50", "<name>"), new BrigadierHarness(imperat, "pair").suggest(player, "pair "));
        assertEquals(List.of(FAILURE, FAILURE), handled);
    }

    @ParameterizedTest
    @ValueSource(strings = {"hint flags bo -broken ", "hint flags bo -broken a", "hint flags bo -broken="})
    void aFlagValueProviderThatThrowsIsReported(String line) {
        assertEquals(List.of(), suggest(line));
        assertFalse(handled.isEmpty());
        handled.forEach(error -> assertSame(FAILURE, error));
    }
}
