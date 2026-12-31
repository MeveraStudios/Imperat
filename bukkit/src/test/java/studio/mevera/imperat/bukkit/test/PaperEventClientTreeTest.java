package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.RootCommandNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.bukkit.test.commands.GreedyAliasBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.QuadCoord;
import studio.mevera.imperat.bukkit.test.commands.QuadCoordArgumentType;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.Either;
import studio.mevera.imperat.context.SuggestionContext;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/** The backend for Paper 1.13 to 1.20.4, which builds its trees when the server asks for them in an event. */
class PaperEventClientTreeTest extends LegacyClientTreeTest {

    private LegacyPaperServer paper;

    @Override
    protected BukkitImperat<BukkitCommandSource> start(ServerMock server) {
        paper = new LegacyPaperServer(server);
        return paper.imperat("Shop");
    }

    @Override
    protected void stop() {
        paper.close();
    }

    @Override
    protected RootCommandNode<PlayerMock> tree() {
        paper.syncCommands();
        return paper.root();
    }

    /** Since 1.19 the server parses the line with its own tree first. */
    @Override
    protected boolean serverAccepts(PlayerMock player, String line) {
        return paper.dispatcher().accepts(player, line.substring(1));
    }

    @Override
    protected void run(PlayerMock player, String line) {
        paper.dispatcher().run(player, line.substring(1));
    }

    /** Not on Spigot, where Bukkit answers the client and completes a word at a time. */
    @ParameterizedTest
    @ValueSource(strings = {
            "@p", "@p -urgent", "@p -color red", "@p -color=red -urgent", "-urgent @p", "-color \"dark red\" @p",
            "\"two words\"", "'a b c'", "'a b c' -urgent", "\"it\\\" is\"", "it's", "\"open", "-5", "-unknown"
    })
    void greedyTextIsCompletedAsAWhole(String before) {
        String line = "/mail send " + before + " ";

        assertEquals(Set.of(line + "good day", line + "good night"), completions(line + "good"));
        assertTrue(completions(line + "good ").containsAll(Set.of(line + "good day", line + "good night")));
        assertEquals(Set.of(line + "good night"), completions(line + "good n"));
        assertEquals(Set.of(), completions(line + "very good n"));
    }

    @RootCommand("mark")
    public static class Mark {

        @Execute
        public void place(
                BukkitCommandSource source,
                @Named("where") QuadCoord where,
                @Named("text") @Suggest("good view") @Greedy String text
        ) {
        }

        @SubCommand("either")
        public void placeOrName(
                BukkitCommandSource source,
                @Named("where") Either<QuadCoord, String> where,
                @Named("text") @Suggest("good view") @Greedy String text
        ) {
        }

        @SubCommand("flag")
        public void flag(
                BukkitCommandSource source,
                @Named("name") String name,
                @Flag("at") QuadCoord at,
                @Named("text") @Suggest("good view") @Greedy String text
        ) {
        }

        @SubCommand("flagor")
        public void flagWithPlaceOrName(
                BukkitCommandSource source,
                @Named("name") String name,
                @Flag("at") Either<QuadCoord, String> at,
                @Named("text") @Suggest("good view") @Greedy String text
        ) {
        }
    }

    @RootCommand("warn")
    public static class Warn {

        @Execute
        public void twoNumbers(
                BukkitCommandSource source,
                @Named("points") Integer points,
                @Named("days") Integer days,
                @Named("reason") @Suggest("bad words") @Greedy String reason
        ) {
        }

        @Execute
        public void name(
                BukkitCommandSource source,
                @Named("name") String name,
                @Named("text") @Suggest("bad manners") @Greedy String text
        ) {
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '^', value = {
            "/mark 1 2 3 4 good v               | /mark 1 2 3 4 good view",
            "/mark either 1 2 3 4 good v        | /mark either 1 2 3 4 good view",
            "/mark either \"my home\" good v      | /mark either \"my home\" good view",
            "/mark flag home -at 1 2 3 4 good v | /mark flag home -at 1 2 3 4 good view",
            "/mark flagor home -at 1 2 3 4 good v | /mark flagor home -at 1 2 3 4 good view",
            "/mark flagor home -at spawn good v | /mark flagor home -at spawn good view",
            "/mark flagor -at spawn home good v | /mark flagor -at spawn home good view",
            "/mark flagor home -at=spawn good v | /mark flagor home -at=spawn good view",
            "/warn Steve bad m                  | /warn Steve bad manners",
            "/warn 5 6 bad w                    | /warn 5 6 bad words"
    })
    void greedyTextStartsBehindAllValuesOfItsOverload(String typed, String expected) {
        imperat().config().registerArgType(QuadCoord.class, new QuadCoordArgumentType());
        imperat().registerCommand(new Mark());
        imperat().registerCommand(new Warn());

        assertEquals(Set.of(expected), completions(typed));
    }

    /** Player names are the default, whose provider compares them with the typed value itself. */
    /** Every flag here can end in two places, so there would be text to complete all over the line. */
    @ParameterizedTest
    @ValueSource(strings = {" -at a", " -at a a a a", " -at a a a a a"})
    void aVeryLongLineOfFlagsWithVaryingLengthIsCompletedInTime(String words) {
        imperat().config().registerArgType(QuadCoord.class, new QuadCoordArgumentType());
        imperat().registerCommand(new Mark());
        String line = "/mark flagor" + words.repeat(32_000 / words.length()) + " good v";

        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> completions(line));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '^', value = {
            "/chat send ~             | /chat send Steve, /chat send -scenario, /chat send -sc",
            "/chat send -sc castle ~  | /chat send -sc castle Steve",
            "/chat send St            | /chat send Steve"
    })
    void greedyTextIsCompletedBeforeItsFirstLetter(String typed, String expected) {
        imperat().registerCommand(new GreedyAliasBrigadierCmd());

        assertEquals(Set.of(expected.split(", ")), completions(typed.replace("~", "")));
    }

    @RootCommand("fail")
    public static class FailsForText {

        @Execute
        public void run(BukkitCommandSource source, @Named("text") @SuggestionProvider(OnlyWords.class) @Greedy String text) {
        }
    }

    public static class OnlyWords implements studio.mevera.imperat.providers.SuggestionProvider<BukkitCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument) {
            if (context.getArgToComplete().value().contains(" ")) {
                throw new IllegalStateException("only single words");
            }
            return List.of("night");
        }
    }

    @Test
    void aFailingCompletionOfTheTextIsReportedAndKeepsTheWords() {
        List<Throwable> reported = new CopyOnWriteArrayList<>();
        imperat().config().setThrowablePrinter(reported::add);
        imperat().registerCommand(new FailsForText());

        assertEquals(Set.of("/fail good night"), assertTimeoutPreemptively(Duration.ofSeconds(30), () -> completions("/fail good n")));
        assertEquals(1, reported.size(), reported.toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"mail send @p good n", "shop:mail send @p -urgent good n"})
    void completionsReplaceTheRightPartBehindExecute(String typed) {
        RootCommandNode<PlayerMock> tree = tree();
        tree.addChild(LiteralArgumentBuilder.<PlayerMock>literal("execute")
                              .then(LiteralArgumentBuilder.<PlayerMock>literal("run").redirect(tree))
                              .build());

        assertEquals(List.of("/execute run " + typed + "ight"), new LegacyClient(tree, player()).complete("/execute run " + typed));
    }
}
