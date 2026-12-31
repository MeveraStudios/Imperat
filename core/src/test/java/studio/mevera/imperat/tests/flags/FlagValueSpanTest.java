package studio.mevera.imperat.tests.flags;

import static org.assertj.core.api.Assertions.assertThat;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.Either;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.ExecutionResult;
import studio.mevera.imperat.exception.DuplicateFlagException;
import studio.mevera.imperat.exception.InvalidSyntaxException;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** A flag value takes as many tokens as its type can use, as long as the rest of the line still matches. */
class FlagValueSpanTest {

    /** Declares two tokens. */
    record Coord(int x, int z) {

        @Override
        public String toString() {
            return "(" + x + " " + z + ")";
        }
    }

    /** Reads everything it is given and accepts three numbers, without declaring a count. */
    record Block(String raw) {

        @Override
        public String toString() {
            return "[" + raw + "]";
        }
    }

    /** Reads three numbers off a snapshot and leaves the rest, like the native Paper types. */
    record Exact(String raw) {

        @Override
        public String toString() {
            return "<" + raw + ">";
        }
    }

    private static final class CoordType extends SimpleArgumentType<TestCommandSource, Coord> {

        CoordType() {
            super(2);
        }

        @Override
        public Coord parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull String input) {
            String[] parts = input.split(" ");
            return new Coord(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
        }
    }

    private static final class BlockType extends ArgumentType<TestCommandSource, Block> {

        @Override
        public Block parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull Cursor<TestCommandSource> cursor) {
            String input = cursor.collectRemaining();
            if (!input.matches("-?\\d+ -?\\d+ -?\\d+")) {
                throw new IllegalArgumentException("not a block: " + input);
            }
            return new Block(input);
        }
    }

    private static final class ExactType extends ArgumentType<TestCommandSource, Exact> {

        @Override
        public Exact parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull Cursor<TestCommandSource> cursor) {
            Cursor<TestCommandSource> attempt = cursor.snapshot();
            String input = Integer.parseInt(attempt.next()) + " " + Integer.parseInt(attempt.next()) + " " + Integer.parseInt(attempt.next());
            cursor.commitFrom(attempt);
            return new Exact(input);
        }
    }

    private static String show(Either<?, ?> value) {
        return value == null ? null : String.valueOf(value.getPrimary().<Object>map(it -> it).orElseGet(() -> value.getFallback().orElseThrow()));
    }

    private final List<String> handled = new ArrayList<>();

    @RootCommand("ef")
    public final class RequiredTarget {

        @Execute
        public void run(
                TestCommandSource source,
                @Named("target") @Suggest({"bob", "ann"}) String target,
                @Flag("at") @Suggest({"home", "1", "2"}) Either<Coord, String> at,
                @Flag("to") @Suggest({"spawn"}) Either<Coord, String> to,
                @Switch("silent") boolean silent
        ) {
            handled.add("target=" + target + " at=" + show(at) + " to=" + show(to) + " silent=" + silent);
        }
    }

    @RootCommand("opt")
    public final class OptionalTarget {

        @Execute
        public void run(TestCommandSource source, @Named("target") @Optional String target, @Flag("at") Either<Coord, String> at) {
            handled.add("target=" + target + " at=" + show(at));
        }
    }

    @RootCommand("home")
    public final class NoPositional {

        @Execute
        public void run(
                TestCommandSource source,
                @Flag("at") Either<Coord, String> at,
                @Flag("block") @Suggest("~") Block block,
                @Flag("exact") @Suggest("~") Exact exact,
                @Flag("coord") @Suggest("0") Coord coord
        ) {
            handled.add("at=" + show(at) + " block=" + block + " exact=" + exact + " coord=" + coord);
        }

        @SubCommand("list")
        public void list(TestCommandSource source) {
            handled.add("list");
        }
    }

    @RootCommand("area")
    public final class UndeclaredCount {

        @Execute
        public void run(
                TestCommandSource source,
                @Named("name") @Suggest("spawn") String name,
                @Flag("block") @Suggest({"~", "-1"}) Block block,
                @Flag("exact") @Suggest({"~", "-1"}) Exact exact,
                @Flag("place") @Suggest("~") Either<Exact, String> place
        ) {
            handled.add("name=" + name + " block=" + block + " exact=" + exact + " place=" + show(place));
        }
    }

    @RootCommand("tag")
    public final class GreedyValue {

        @Execute
        public void run(
                TestCommandSource source,
                @Named("target") @Suggest("bob") String target,
                @Flag("tags") @Suggest({"red", "blue"}) List<String> tags,
                @Flag("ids") List<Integer> ids,
                @Switch("silent") boolean silent
        ) {
            handled.add("target=" + target + " tags=" + tags + " ids=" + ids + " silent=" + silent);
        }
    }

    @RootCommand("say")
    public final class GreedyMessage {

        @Execute
        public void run(
                TestCommandSource source,
                @Named("message") @Greedy String message,
                @Flag("at") Either<Coord, String> at,
                @Flag("exact") Exact exact
        ) {
            handled.add("message=" + message + " at=" + show(at) + " exact=" + exact);
        }
    }

    @RootCommand("short")
    public final class LimitedMessage {

        @Execute
        public void run(TestCommandSource source, @Named("message") @Greedy(limit = 2) String message, @Flag("at") Either<Coord, String> at) {
            handled.add("message=" + message + " at=" + show(at));
        }
    }

    @RootCommand("warp")
    public final class Overloads {

        @Execute
        public void toName(TestCommandSource source, @Named("name") String name, @Flag("at") Either<Coord, String> at) {
            handled.add("name=" + name + " at=" + show(at));
        }

        @Execute
        public void toNameInWorld(
                TestCommandSource source, @Named("name") String name, @Named("world") String world, @Flag("at") Either<Coord, String> at
        ) {
            handled.add("name=" + name + " world=" + world + " at=" + show(at));
        }

        @SubCommand("set")
        public void set(TestCommandSource source, @Named("name") String name, @Flag("exact") Exact exact) {
            handled.add("set name=" + name + " exact=" + exact);
        }
    }

    @RootCommand("wrap")
    public final class Wrapped {

        @Execute
        public void run(
                TestCommandSource source,
                @Flag("maybe") java.util.Optional<Either<Coord, String>> maybe,
                @Flag("later") CompletableFuture<Coord> later,
                @Flag("words") CompletableFuture<List<String>> words
        ) {
            handled.add("maybe=" + (maybe == null ? null : show(maybe.orElseThrow()))
                                + " later=" + (later == null ? null : later.join())
                                + " words=" + (words == null ? null : words.join()));
        }
    }

    private TestImperat imperat;
    private final TestCommandSource source = new TestCommandSource(System.out) {
        @Override
        public void sendMsg(String message) {
        }
    };

    @BeforeEach
    void setUp() {
        imperat = TestImperatConfig.builder()
                          .argType(Coord.class, new CoordType())
                          .argType(Block.class, new BlockType())
                          .argType(Exact.class, new ExactType())
                          .build();
        for (Object command : List.of(new RequiredTarget(), new OptionalTarget(), new NoPositional(), new UndeclaredCount(),
                new GreedyValue(), new GreedyMessage(), new LimitedMessage(), new Overloads(), new Wrapped())) {
            imperat.registerCommand(command);
        }
    }

    private ExecutionResult<TestCommandSource> run(String line) {
        return imperat.execute(source, line);
    }

    private List<String> complete(String line) {
        return imperat.autoComplete(source, line).join();
    }

    private void assertHandled(String line, String expected) {
        assertThat(run(line).getError()).isNull();
        assertThat(handled).containsExactly(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "ef bob -at 1 2              | target=bob at=(1 2) to=null silent=false",
            "ef -at 1 2 bob              | target=bob at=(1 2) to=null silent=false",
            "ef bob -at -1 -2            | target=bob at=(-1 -2) to=null silent=false",
            "ef bob -at 1 2 -silent      | target=bob at=(1 2) to=null silent=true",
            "ef -silent -at 1 2 bob      | target=bob at=(1 2) to=null silent=true",
            "ef bob -at 1 2 -to 3 4      | target=bob at=(1 2) to=(3 4) silent=false",
            "ef -at 1 2 -to 3 4 bob      | target=bob at=(1 2) to=(3 4) silent=false",
            "ef -at 1 2 bob -to 3 4      | target=bob at=(1 2) to=(3 4) silent=false",
            "ef bob -at home -to 3 4     | target=bob at=home to=(3 4) silent=false",
            "ef -at 1 2 -to spawn bob    | target=bob at=(1 2) to=spawn silent=false",
            "opt -at 1 2 bob             | target=bob at=(1 2)",
            "opt bob -at 1 2             | target=bob at=(1 2)",
            "home -at 1 2                | at=(1 2) block=null exact=null coord=null",
            "wrap -maybe 1 2             | maybe=(1 2) later=null words=null"
    })
    void eitherTakesTheTokensOfItsLongerAlternative(String line, String expected) {
        assertHandled(line, expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "area spawn -block 1 2 3               | name=spawn block=[1 2 3] exact=null place=null",
            "area -block 1 2 3 spawn               | name=spawn block=[1 2 3] exact=null place=null",
            "area spawn -block -1 2 -3             | name=spawn block=[-1 2 -3] exact=null place=null",
            "area spawn -exact 1 2 3               | name=spawn block=null exact=<1 2 3> place=null",
            "area -exact 1 2 3 spawn               | name=spawn block=null exact=<1 2 3> place=null",
            "area -exact 1 2 3 -block 4 5 6 spawn  | name=spawn block=[4 5 6] exact=<1 2 3> place=null",
            "area -place 1 2 3 spawn               | name=spawn block=null exact=null place=<1 2 3>",
            "area -place market spawn              | name=spawn block=null exact=null place=market",
            "say -exact 1 2 3 hello you            | message=hello you at=null exact=<1 2 3>",
            "say hello -exact 1 2 3 you            | message=hello you at=null exact=<1 2 3>"
    })
    void aTypeWithoutADeclaredCountTakesWhatItReads(String line, String expected) {
        assertHandled(line, expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "tag bob -tags a b c             | target=bob tags=[a, b, c] ids=null silent=false",
            "tag bob -tags a b -silent       | target=bob tags=[a, b] ids=null silent=true",
            "tag bob -tags a b -ids 1 2 3    | target=bob tags=[a, b] ids=[1, 2, 3] silent=false",
            "tag -tags a b c bob             | target=bob tags=[a, b, c] ids=null silent=false",
            "tag -ids 1 2 bob -tags a b      | target=bob tags=[a, b] ids=[1, 2] silent=false"
    })
    void aGreedyTypeStopsAtTheNextFlagAndLeavesRequiredArguments(String line, String expected) {
        assertHandled(line, expected);
    }

    /** Flags are served from left to right; the required target takes what the last one can spare. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "ef -at 1 2 -to 3 4              | target=4 at=(1 2) to=3 silent=false",
            "tag -ids 1 2 3 -tags a b c      | target=c tags=[a, b] ids=[1, 2, 3] silent=false"
    })
    void anEarlierFlagKeepsItsTokensWhenTwoCompete(String line, String expected) {
        assertHandled(line, expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "warp spawn nether -at 1 2      | name=spawn world=nether at=(1 2)",
            "warp spawn -at 1 2 nether      | name=spawn world=nether at=(1 2)",
            "warp -at 1 2 spawn nether      | name=spawn world=nether at=(1 2)",
            "warp spawn -at home            | name=spawn at=home",
            "warp set spawn -exact 1 2 3    | set name=spawn exact=<1 2 3>",
            "warp set -exact 1 2 3 spawn    | set name=spawn exact=<1 2 3>"
    })
    void everyOverloadIsConsidered(String line, String expected) {
        assertHandled(line, expected);
    }

    /** These lines matched before flag values could span a varying number of tokens. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '\'', value = {
            "ef bob -at home                | target=bob at=home to=null silent=false",
            "ef -at home bob                | target=bob at=home to=null silent=false",
            "ef bob -at 1                   | target=bob at=1 to=null silent=false",
            "ef -at 1 2                     | target=2 at=1 to=null silent=false",
            "ef -at 1 -silent 2             | target=2 at=1 to=null silent=true",
            "ef bob -at=1                   | target=bob at=1 to=null silent=false",
            "ef -at=1 bob                   | target=bob at=1 to=null silent=false",
            "ef bob -at \"1 2\"             | target=bob at=1 2 to=null silent=false",
            "ef -at \"1 2\" bob             | target=bob at=1 2 to=null silent=false",
            "opt -at 1 2                    | target=2 at=1",
            "tag -tags a b                  | target=b tags=[a] ids=null silent=false",
            "say -at 1 2 hello              | message=2 hello at=1 exact=null",
            "say hello -at 1 2              | message=hello 2 at=1 exact=null",
            "short -at 1 2 hello ignored    | message=2 hello at=1",
            "warp spawn -at 1 2             | name=spawn world=2 at=1",
            "home -coord 1 2                | at=null block=null exact=null coord=(1 2)",
            "home list                      | list",
            "wrap -maybe home               | maybe=home later=null words=null",
            "wrap -later 1 2                | maybe=null later=(1 2) words=null",
            "wrap -words a                  | maybe=null later=null words=[a]"
    })
    void aLineThatMatchesWithTheDeclaredCountsKeepsItsMeaning(String line, String expected) {
        assertHandled(line, expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ef bob -at home extra", "ef bob -at 1 2 3", "ef -at 1 2 bob extra", "ef bob -at=1 2", "home -block 1 2", "home -block=1 2 3 4",
            "area spawn -block 1 2 3 4", "area spawn -exact 1 2 3 4", "area spawn -exact 1 2 x", "tag bob -ids 1 2 x", "wrap -words a b"
    })
    void tokensTheTypeCannotUseAreStillRejected(String line) {
        assertThat(run(line).getError()).isInstanceOf(InvalidSyntaxException.class);
        assertThat(handled).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ef bob -at", "ef -at -silent bob", "ef bob -at -to 1", "area spawn -exact", "tag bob -tags -silent"})
    void aMissingValueIsStillReported(String line) {
        assertThat(run(line).getError()).isInstanceOfSatisfying(ResponseException.class,
                error -> assertThat(error.getResponseKey()).isEqualTo(ResponseKey.MISSING_FLAG_INPUT));
        assertThat(handled).isEmpty();
    }

    @Test
    void aRepeatedFlagIsReportedAfterAValueOfSeveralTokens() {
        assertThat(run("ef bob -at 1 2 -at 3 4").getError()).isInstanceOf(DuplicateFlagException.class);
    }

    @Test
    @Timeout(10)
    void aLongLineThatMatchesNothingIsRejectedQuickly() {
        String words = " word".repeat(200);

        assertThat(run("tag -tags" + words + " -ids" + words).hasFailed()).isTrue();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            // The first token always belongs to the flag.
            "ef -at                | home 1 2",
            // "1" may be a whole value or the start of a position.
            "ef -at 1              | bob ann -to -silent home 1 2",
            "ef bob -at 1          | -to -silent home 1 2",
            "ef -at -1             | bob ann -to -silent home 1 2",
            // "home" can only be a whole value.
            "ef -at home           | bob ann -to -silent",
            // Either "1" at the target "2", or the position "1 2" before the target.
            "ef -at 1 2            | -to -silent bob ann",
            "ef -at 1 2 bob        | -to -silent",
            "ef bob -at 1 2        | -to -silent",
            "ef -at 1 2 -to        | spawn",
            "ef -at 1 2 -to 3 4    | bob ann -silent",
            "ef bob -at=1          | -to -silent",
            "tag -tags             | red blue",
            "tag -tags a           | bob -ids -silent red blue",
            "tag bob -tags a b     | -ids -silent red blue"
    })
    void completionOffersEveryWayToContinue(String line, String expected) {
        assertThat(complete(line + " ")).containsExactly(expected.split(" "));
    }

    @ParameterizedTest
    @ValueSource(strings = {"block", "exact"})
    void completionStaysInAnUndeclaredValueUntilItIsComplete(String flag) {
        String line = "area -" + flag;

        assertThat(complete(line + " ")).containsExactly("~", "-1");
        assertThat(complete(line + " 1 ")).containsExactly("~", "-1");
        assertThat(complete(line + " 1 -2 ")).containsExactly("~", "-1");
        assertThat(complete(line + " 1 -2 3 ")).contains("spawn").doesNotContain("~", "-1", "-" + flag);
        assertThat(complete(line + " 1 -2 3 spawn ")).doesNotContain("spawn", "~", "-1", "-" + flag);
    }

    @Test
    void completionOfAnAlternativeWithoutADeclaredCount() {
        assertThat(complete("area -place 1 ")).contains("~", "spawn");
        assertThat(complete("area -place 1 2 ")).contains("~");
        assertThat(complete("area -place 1 2 3 ")).contains("spawn").doesNotContain("~");
        assertThat(complete("area -place market ")).contains("spawn").doesNotContain("~");
    }

    /** With only a subcommand after the flag, an unfinished value leaves no other way to read the line. */
    @ParameterizedTest
    @CsvSource({"home -block 1 2 ,~", "home -exact 1 -2 ,~", "home -coord 1 ,0", "home -coord -1 ,0"})
    void completionOfAnUnfinishedValueBeforeASubcommand(String line, String expected) {
        assertThat(complete(line + " ")).containsExactly(expected);
    }

    @Test
    void completionFiltersEveryReadingByTheTypedPrefix() {
        assertThat(complete("ef -at 1 b")).containsExactly("bob");
        assertThat(complete("ef -at 1 h")).containsExactly("home");
        assertThat(complete("ef -at 1 2 a")).containsExactly("ann");
        assertThat(complete("ef -at 1 2 -")).containsExactly("-to", "-silent");
    }
}
