package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.ParseOrder;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.backend.modern.ModernPaperBrigadierManager;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.SuggestionContext;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Only one of several optional arguments has a node beside that of a greedy text. Brigadier and Imperat may disagree
 * about which one it is, because Brigadier reads a flag or a number as whatever takes it first. The node of the text
 * then has to suggest the argument that Imperat expects.
 */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class BukkitBrigadierOptionalsBesideGreedyTest {

    /** The names of the arguments whose {@link Counted} provider was asked. */
    private static final List<String> ASKED = new CopyOnWriteArrayList<>();

    /** Suggests a word made of the name of the argument. */
    public static final class Counted implements studio.mevera.imperat.providers.SuggestionProvider<BukkitCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument) {
            ASKED.add(argument.getName());
            return List.of("a-" + argument.getName());
        }
    }

    @RootCommand("mute")
    public static final class MuteCommand {

        @Execute
        public void reason(
                BukkitCommandSource source,
                @Named("player") @Suggest({"bob", "ben"}) String player,
                @Named("reason") @Greedy @Suggest({"hello", "bye"}) String reason,
                @Switch("silent") boolean silent
        ) {
        }

        @Execute
        public void days(
                BukkitCommandSource source,
                @Named("player") @Suggest({"bob", "ben"}) String player,
                @Optional @Named("days") @Suggest({"5", "50"}) Integer days,
                @Optional @Named("severity") @Suggest({"low", "high"}) String severity,
                @Switch("silent") boolean silent
        ) {
        }
    }

    /** Has the optional arguments, the text and another overload directly behind its name. */
    @RootCommand("two")
    public static final class TwoCommand {

        @Execute
        public void numbers(
                BukkitCommandSource source,
                @Named("n") @Suggest({"1", "11"}) Integer n,
                @Named("m") @Suggest({"2", "22"}) Integer m,
                @Named("text") @Greedy @Suggest({"tic", "toc"}) String text
        ) {
        }

        @Execute
        public void note(BukkitCommandSource source, @Named("note") @Greedy @Suggest({"hello", "bye"}) String note) {
        }

        @Execute
        public void days(
                BukkitCommandSource source,
                @Optional @Named("days") @Suggest({"5", "50"}) Integer days,
                @Optional @Named("severity") @Suggest({"low", "high"}) String severity
        ) {
        }
    }

    /** The last optional argument is a text as well. */
    @RootCommand("ban")
    public static final class BanCommand {

        @Execute
        @ParseOrder(2)
        public void reason(
                BukkitCommandSource source,
                @Named("player") @Suggest({"bob", "ben"}) String player,
                @Named("reason") @Greedy @Suggest({"hacking", "spam"}) String reason,
                @Switch("silent") boolean silent
        ) {
        }

        @Execute
        @ParseOrder(1)
        public void days(
                BukkitCommandSource source,
                @Named("player") @Suggest({"bob", "ben"}) String player,
                @Optional @Named("days") @Suggest({"5", "50"}) Integer days,
                @Optional @Named("note") @Greedy @Suggest({"appeal", "evidence"}) String note,
                @Switch("silent") boolean silent
        ) {
        }
    }

    @RootCommand("count")
    public static final class CountCommand {

        @Execute
        public void text(BukkitCommandSource source, @Named("text") @Greedy @SuggestionProvider(Counted.class) String text) {
        }

        @Execute
        public void optionals(
                BukkitCommandSource source,
                @Optional @Named("first") @SuggestionProvider(Counted.class) Integer first,
                @Optional @Named("second") @SuggestionProvider(Counted.class) Boolean second,
                @Optional @Named("third") @SuggestionProvider(Counted.class) String third
        ) {
        }
    }

    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        var server = MockBukkit.mock();
        imperat = MockBukkit.load(TestImperatPlugin.class).getImperat();
        imperat.registerCommands(new MuteCommand(), new TwoCommand(), new BanCommand(), new CountCommand());
        player = server.addPlayer();
        ASKED.clear();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    /** The command with every backend's kind of argument types. */
    private Map<String, BrigadierHarness> everyKindOf(String line) {
        String command = line.split(" ")[0];
        Map<String, BrigadierHarness> kinds = new LinkedHashMap<>();
        kinds.put("string", new BrigadierHarness(imperat, command));
        kinds.put("native", BrigadierHarness.withNativeTypes(imperat, command));
        kinds.put("paper", new BrigadierHarness(new ModernPaperBrigadierManager<>(imperat), imperat, command));
        return kinds;
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "'mute bob '            | -silent,5,50,bye,hello",
            "'mute bob h'           | hello",
            "'mute bob -silent 5'   | 50",
            "'mute bob -5 '         | -silent,5,50,bye,hello,high,low",
            "'mute bob 5 l'         | low",
            "'mute bob 5 h'         | hello,high",
            "'mute bob 5 -silent l' | low",
            "'mute bob 5 -silent h' | hello,high",
            "'mute -silent bob 5'   | 50",
            "'mute -silent bob 5 l' | low",
            "'two -5 '              | 1,11,5,50,bye,hello,high,low",
            "'two 5 l'              | low",
            "'ban bob 5 a'          | appeal",
            "'ban bob -silent 5 a'  | appeal",
            "'ban -silent bob 5 a'  | appeal"
    })
    void theArgumentThatImperatExpectsIsSuggested(String line, String expected) {
        everyKindOf(line).forEach((kind, harness) ->
                assertEquals(List.of(expected.split(",")), harness.suggest(player, line), () -> kind + ": " + line));
    }

    /** A native number does not take the flag, so the text starts with it, and that is the text to be completed. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "'mute bob -silent h'|hello,high", "'mute bob -silent 5 l'|low", "'mute bob -silent 5 h'|hello,high",
            "'ban bob -silent 5 '|appeal,evidence,hacking,spam", "'ban -silent bob 5 '|appeal,evidence,hacking,spam"
    })
    void aFlagInTheWrongNodeDoesNotMatter(String line, String expected) {
        var kinds = everyKindOf(line);
        kinds.remove("native");
        kinds.forEach((kind, harness) -> assertEquals(List.of(expected.split(",")), harness.suggest(player, line), kind));
    }

    /** The flag is a player here, and the player starts the text. */
    @Test
    void theOptionalThatFollowsIsSuggestedBesideTheFirstOne() {
        assertEquals(
                List.of("5", "50", "bye", "hello", "high", "low"),
                BrigadierHarness.withNativeTypes(imperat, "mute").suggest(player, "mute -silent bob 5 ")
        );
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "'mute bob -silent 5'|50", "'mute bob 5 -silent l'|low", "'mute bob '|-silent,5,50,bye,hello,high,low"
    })
    void overlappingSuggestionsShowThemToo(String line, String expected) {
        imperat.config().setOptionalParameterSuggestionOverlap(true);

        everyKindOf(line).forEach((kind, harness) ->
                assertEquals(List.of(expected.split(",")), harness.suggest(player, line), kind));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "'count a'|first,text", "'count 1 a'|second,text", "'count 1 true a'|text,third"
    })
    void eachProviderIsAskedOnce(String line, String expected) {
        everyKindOf(line).forEach((kind, harness) -> {
            ASKED.clear();
            harness.suggest(player, line);
            assertEquals(List.of(expected.split(",")), ASKED.stream().sorted().toList(), kind);
        });
    }
}
