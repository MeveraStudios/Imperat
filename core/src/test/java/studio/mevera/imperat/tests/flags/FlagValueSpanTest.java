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
import studio.mevera.imperat.annotations.types.ParseOrder;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.Either;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.command.arguments.type.GreedyArgumentType;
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

    /** One token like {@code world;1;2}, but declared greedy like the Bukkit location type. */
    record Spot(String raw) {

        @Override
        public String toString() {
            return "@" + raw;
        }
    }

    private static final class SpotType extends GreedyArgumentType<TestCommandSource, Spot> {

        SpotType() {
            super(Spot.class);
        }

        @Override
        public Spot parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull String input) {
            if (!input.matches("\\w+;-?\\d+;-?\\d+")) {
                throw new IllegalArgumentException("not a spot: " + input);
            }
            return new Spot(input);
        }
    }

    /** Looks at the token before reading it, so a rejected value leaves the cursor where it was. */
    record Color(String raw) {

        @Override
        public String toString() {
            return raw;
        }
    }

    private static final class ColorType extends ArgumentType<TestCommandSource, Color> {

        @Override
        public Color parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull Cursor<TestCommandSource> cursor) {
            if (!"red".equals(cursor.peek())) {
                throw new IllegalArgumentException("not a color: " + cursor.peek());
            }
            return new Color(cursor.next());
        }
    }

    /** A world, optionally followed by up to two numbers. */
    record Loc(String raw) {

        @Override
        public String toString() {
            return raw;
        }
    }

    private static final class LocType extends ArgumentType<TestCommandSource, Loc> {

        @Override
        public Loc parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull Cursor<TestCommandSource> cursor) {
            String input = cursor.collectRemaining();
            if (!input.matches("[a-z]\\w*( \\d+){0,2}")) {
                throw new IllegalArgumentException("not a location: " + input);
            }
            return new Loc(input);
        }
    }

    /** Stands for a type whose parsing is expensive, such as a player lookup. */
    record Account(String name) {

        @Override
        public String toString() {
            return name;
        }
    }

    private final class AccountType extends SimpleArgumentType<TestCommandSource, Account> {

        @Override
        public Account parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull String input) {
            accountLookups++;
            if (input.equals("nobody")) {
                throw new IllegalArgumentException("no such account");
            }
            return new Account(input);
        }
    }

    private int accountLookups;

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

    @RootCommand("slots")
    public final class AlternativesThatReadEverything {

        @Execute
        public void run(
                TestCommandSource source,
                @Named("who") @Suggest("bob") String who,
                @Flag("ids") Either<List<Integer>, String> ids,
                @Flag("place") Either<Block, Coord> place,
                @Flag("maybe") java.util.Optional<Either<Block, String>> maybe
        ) {
            handled.add("who=" + who + " ids=" + show(ids) + " place=" + show(place)
                                + " maybe=" + (maybe == null ? null : show(maybe.orElse(null))));
        }
    }

    @RootCommand("tag")
    public final class GreedyValue {

        @Execute
        public void run(
                TestCommandSource source,
                @Named("target") @Suggest("bob") String target,
                @Flag("tags") @Suggest({"red", "blue"}) List<String> tags,
                @Flag("ids") @Suggest({"10", "20"}) List<Integer> ids,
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

    /** Overloads share nodes, so what they accept depends on which one is parsed first; the JVM returns methods in any order. */
    @RootCommand("warp")
    public final class Overloads {

        @ParseOrder(1)
        @Execute
        public void toName(TestCommandSource source, @Named("name") String name, @Flag("at") Either<Coord, String> at) {
            handled.add("name=" + name + " at=" + show(at));
        }

        @ParseOrder(2)
        @Execute
        public void toNameInWorld(
                TestCommandSource source, @Named("name") String name, @Named("world") String world, @Flag("at") Either<Coord, String> at
        ) {
            handled.add("name=" + name + " world=" + world + " at=" + show(at));
        }

        @ParseOrder(3)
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

    @RootCommand("cfg")
    public final class SubcommandFlags {

        @Execute
        public void run(
                TestCommandSource source,
                @Flag("tags") @Suggest("red") List<String> tags,
                @Flag("at") Either<Coord, String> at,
                @Switch("dry") boolean dry
        ) {
            handled.add("tags=" + tags + " at=" + show(at) + " dry=" + dry);
        }

        @SubCommand("set")
        public void set(
                TestCommandSource source,
                @Named("name") @Suggest("home") String name,
                @Flag("exact") @Suggest("~") Exact exact,
                @Flag("ids") @Suggest("7") List<Integer> ids,
                @Flag("words") List<String> words,
                @Switch("force") boolean force
        ) {
            handled.add("set name=" + name + " exact=" + exact + " ids=" + ids + " words=" + words + " force=" + force);
        }

        /** Has a flag with the same name as one of the outer command. */
        @SubCommand("add")
        public void add(
                TestCommandSource source, @Named("name") @Suggest("lamp") String name, @Flag("tags") @Suggest("blue") List<String> tags
        ) {
            handled.add("add name=" + name + " tags=" + tags);
        }

        @SubCommand("list")
        public void list(TestCommandSource source) {
            handled.add("list");
        }
    }

    @RootCommand("mk")
    public final class OverloadsWithTheirOwnFlags {

        @ParseOrder(1)
        @Execute
        public void named(TestCommandSource source, @Named("name") String name, @Flag("tags") List<String> tags) {
            handled.add("name=" + name + " tags=" + tags);
        }

        @ParseOrder(2)
        @Execute
        public void inWorld(
                TestCommandSource source,
                @Named("name") String name,
                @Named("world") @Suggest("nether") String world,
                @Flag("tags") List<String> tags,
                @Flag("exact") Exact exact,
                @Switch("fast") boolean fast
        ) {
            handled.add("name=" + name + " world=" + world + " tags=" + tags + " exact=" + exact + " fast=" + fast);
        }
    }

    @RootCommand("over")
    public final class OverloadsWithOneFlagOfTwoTypes {

        @ParseOrder(1)
        @Execute
        public void a(TestCommandSource source, @Named("name") String name, @Flag("at") Either<Coord, String> at) {
            handled.add("name=" + name + " at=" + show(at));
        }

        @ParseOrder(2)
        @Execute
        public void b(TestCommandSource source, @Named("name") String name, @Named("world") String world, @Flag("at") Exact at) {
            handled.add("name=" + name + " world=" + world + " at=" + at);
        }
    }

    @RootCommand("kit")
    public final class SubcommandBesidesAnArgument {

        @Execute
        public void run(TestCommandSource source, @Named("target") String target, @Flag("tags") List<String> tags) {
            handled.add("target=" + target + " tags=" + tags);
        }

        @SubCommand("list")
        public void list(TestCommandSource source) {
            handled.add("list");
        }
    }

    @RootCommand("ride")
    public final class TwoRequired {

        @Execute
        public void run(
                TestCommandSource source, @Named("from") String from, @Named("to") String to, @Flag("at") Either<Coord, String> at
        ) {
            handled.add("from=" + from + " to=" + to + " at=" + show(at));
        }
    }

    @RootCommand("tp")
    public final class OptionalAfterTheFlag {

        @Execute
        public void run(
                TestCommandSource source,
                @Named("account") Account account,
                @Named("mode") @Optional String mode,
                @Flag("spot") @Suggest("world;0;0") Spot spot,
                @Flag("color") @Suggest("red") Color color,
                @Flag("ids") @Suggest("7") List<Integer> ids,
                @Flag("nums") List<Integer> nums
        ) {
            handled.add("account=" + account + " mode=" + mode + " spot=" + spot + " color=" + color + " ids=" + ids + " nums=" + nums);
        }
    }

    /** The name of a subcommand is also a valid first argument, and both declare the same flags. */
    @RootCommand("arena")
    public final class SubcommandsBesideAnArgument {

        @Execute
        public void run(
                TestCommandSource source,
                @Named("name") @Suggest("desert") String name,
                @Flag("tags") @Suggest({"t1", "t2"}) List<String> tags,
                @Flag("loc") @Suggest("world") Loc loc
        ) {
            handled.add("ARENA name=" + name + " tags=" + tags + " loc=" + loc);
        }

        @SubCommand("delete")
        public void delete(
                TestCommandSource source,
                @Named("name") @Suggest({"d1", "d2"}) String name,
                @Flag("tags") @Suggest({"t1", "t2"}) List<String> tags,
                @Flag("loc") @Suggest("world") Loc loc
        ) {
            handled.add("delete name=" + name + " tags=" + tags + " loc=" + loc);
        }

        @SubCommand("resize")
        public void resize(
                TestCommandSource source,
                @Named("size") @Suggest({"5", "10"}) int size,
                @Flag("tags") @Suggest({"t1", "t2"}) List<String> tags,
                @Flag("loc") @Suggest("world") Loc loc
        ) {
            handled.add("resize size=" + size + " tags=" + tags + " loc=" + loc);
        }

        @SubCommand("list")
        public void list(TestCommandSource source) {
            handled.add("list");
        }
    }

    @RootCommand("team")
    public final class SubcommandBesideAnOptionalArgument {

        @Execute
        public void run(TestCommandSource source, @Named("name") @Optional String name, @Flag("members") List<String> members) {
            handled.add("TEAM name=" + name + " members=" + members);
        }

        @SubCommand("remove")
        public void remove(TestCommandSource source, @Named("name") String name, @Flag("members") List<String> members) {
            handled.add("remove name=" + name + " members=" + members);
        }
    }

    /** The outer command takes any words, so it can read every line that a subcommand rejects. */
    @RootCommand("ban")
    public final class SubcommandsBesideAMessage {

        @Execute
        public void run(
                TestCommandSource source,
                @Named("player") String player,
                @Named("reason") @Greedy String reason,
                @Flag("tags") List<String> tags,
                @Flag("n") Integer n
        ) {
            handled.add("BAN player=" + player + " reason=" + reason + " tags=" + tags + " n=" + n);
        }

        @SubCommand("list")
        public void list(TestCommandSource source, @Named("page") @Optional Integer page, @Flag("tags") List<String> tags, @Flag("n") Integer n) {
            handled.add("list page=" + page + " tags=" + tags + " n=" + n);
        }

        @SubCommand("info")
        public void info(
                TestCommandSource source, @Named("who") String who, @Named("page") @Optional Integer page, @Flag("tags") List<String> tags
        ) {
            handled.add("info who=" + who + " page=" + page + " tags=" + tags);
        }

        @SubCommand("limit")
        public void limit(TestCommandSource source, @Named("size") int size, @Flag("tags") List<String> tags) {
            handled.add("limit size=" + size + " tags=" + tags);
        }
    }

    /** With the largest count for the flag, {@code paint} cannot read its color, but the outer command matches. */
    @RootCommand("wall")
    public final class SubcommandWithAPickyArgument {

        @Execute
        public void run(
                TestCommandSource source, @Named("name") String name, @Named("mode") @Optional String mode, @Flag("loc") Loc loc, @Flag("tags") List<String> tags
        ) {
            handled.add("WALL name=" + name + " mode=" + mode + " loc=" + loc + " tags=" + tags);
        }

        @SubCommand("paint")
        public void paint(
                TestCommandSource source, @Named("shade") int shade, @Named("mode") @Optional String mode, @Flag("loc") Loc loc, @Flag("tags") List<String> tags
        ) {
            handled.add("paint shade=" + shade + " mode=" + mode + " loc=" + loc + " tags=" + tags);
        }
    }

    @RootCommand("guild")
    public final class NestedSubcommands {

        @Execute
        public void run(TestCommandSource source, @Named("guild") String guild, @Flag("tags") List<String> tags) {
            handled.add("GUILD guild=" + guild + " tags=" + tags);
        }

        @SubCommand("rank")
        public final class Rank {

            @Execute
            public void run(TestCommandSource source, @Named("rank") String rank, @Flag("tags") List<String> tags) {
                handled.add("RANK rank=" + rank + " tags=" + tags);
            }

            @SubCommand("set")
            public void set(TestCommandSource source, @Named("level") int level, @Flag("tags") List<String> tags) {
                handled.add("set level=" + level + " tags=" + tags);
            }
        }
    }

    /** {@code clear} has nothing but a flag, which may therefore come before its name. */
    @RootCommand("box")
    public final class SubcommandWithOnlyAFlag {

        @Execute
        public void run(TestCommandSource source, @Named("name") @Suggest("blue") String name, @Flag("tags") @Suggest("t1") List<String> tags) {
            handled.add("BOX name=" + name + " tags=" + tags);
        }

        @SubCommand("clear")
        public void clear(TestCommandSource source, @Flag("tags") @Suggest("t1") List<String> tags) {
            handled.add("clear tags=" + tags);
        }
    }

    /** The literals are part of the pathway here, and both pathways share the nodes up to {@code mark}. */
    public final class LiteralsAfterAnArgument {

        @ParseOrder(1)
        @PathwayCommand("zone <zone> mark <spot> -tags")
        public void mark(TestCommandSource source, String zone, String spot, @Flag("tags") List<String> tags) {
            handled.add("mark zone=" + zone + " spot=" + spot + " tags=" + tags);
        }

        @ParseOrder(2)
        @PathwayCommand("zone <zone> mark <spot> <color> -tags")
        public void markInColor(TestCommandSource source, String zone, String spot, String color, @Flag("tags") List<String> tags) {
            handled.add("mark zone=" + zone + " spot=" + spot + " color=" + color + " tags=" + tags);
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
                          .argType(Spot.class, new SpotType())
                          .argType(Color.class, new ColorType())
                          .argType(Account.class, new AccountType())
                          .argType(Loc.class, new LocType())
                          .build();
        for (Object command : List.of(new RequiredTarget(), new OptionalTarget(), new NoPositional(), new UndeclaredCount(),
                new GreedyValue(), new GreedyMessage(), new LimitedMessage(), new Overloads(), new Wrapped(), new SubcommandFlags(),
                new AlternativesThatReadEverything(),
                new OverloadsWithTheirOwnFlags(), new OverloadsWithOneFlagOfTwoTypes(), new SubcommandBesidesAnArgument(), new TwoRequired(),
                new OptionalAfterTheFlag(), new SubcommandsBesideAnArgument(), new SubcommandBesideAnOptionalArgument(),
                new SubcommandsBesideAMessage(), new SubcommandWithAPickyArgument(), new NestedSubcommands(), new LiteralsAfterAnArgument(),
                new SubcommandWithOnlyAFlag())) {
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

    /** With the positional behind it, the first alternative fails and the second one reads less than the value has. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "slots bob -ids 1 2 3                | who=bob ids=[1, 2, 3] place=null maybe=null",
            "slots -ids 1 2 3 bob                | who=bob ids=[1, 2, 3] place=null maybe=null",
            "slots -ids mine bob                 | who=bob ids=mine place=null maybe=null",
            "slots -place 1 2 3 bob              | who=bob ids=null place=[1 2 3] maybe=null",
            "slots -place 1 2 bob                | who=bob ids=null place=(1 2) maybe=null",
            "slots -place 1 2 3 -ids 4 5 bob     | who=bob ids=[4, 5] place=[1 2 3] maybe=null",
            "slots -maybe 1 2 3 bob              | who=bob ids=null place=null maybe=[1 2 3]"
    })
    void anAlternativeThatReadsEverythingLeavesTheRequiredArgument(String line, String expected) {
        assertHandled(line, expected);
        if (line.endsWith(" bob")) {
            assertThat(complete(line.substring(0, line.length() - 3))).contains("bob");
        }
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

    /** A value of the outer command ends where a subcommand, or one of the flags below it, starts. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "cfg -tags a set home -ids 1 2           | set name=home exact=null ids=[1, 2] words=null force=false",
            "cfg -tags a set home -exact 1 2 3       | set name=home exact=<1 2 3> ids=null words=null force=false",
            "cfg -tags a b set home                  | set name=home exact=null ids=null words=null force=false",
            "cfg -tags a b set home -ids 1 2 -force  | set name=home exact=null ids=[1, 2] words=null force=true",
            "cfg -tags a b set -ids 1 2 home         | set name=home exact=null ids=[1, 2] words=null force=false",
            "cfg -at 1 2 set home -exact 1 2 3       | set name=home exact=<1 2 3> ids=null words=null force=false",
            "cfg -dry -tags a b list                 | list",
            "cfg -tags a b add lamp -tags c d        | add name=lamp tags=[c, d]",
            "cfg -tags a b -dry                      | tags=[a, b] at=null dry=true",
            // The first token always belongs to the flag, and past the subcommand its name is an ordinary word.
            "cfg -tags set b                         | tags=[set, b] at=null dry=false",
            "cfg set home -words a set list          | set name=home exact=null ids=null words=[a, set, list] force=false",
            "kit bob -tags a list                    | target=bob tags=[a, list]",
            "kit -tags a b list                      | target=list tags=[a, b]"
    })
    void aValueLeavesTheSubcommandAndItsFlags(String line, String expected) {
        assertHandled(line, expected);
    }

    /** The outer command could read these lines too, with the name of the subcommand as its argument. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "arena delete -tags a b d1            | delete name=d1 tags=[a, b] loc=null",
            "arena delete -tags a b c d1          | delete name=d1 tags=[a, b, c] loc=null",
            "arena delete d1 -tags a b            | delete name=d1 tags=[a, b] loc=null",
            "arena delete -loc w1 2 d1            | delete name=d1 tags=null loc=w1 2",
            "arena delete -loc w1 2 3 -tags a b d1 | delete name=d1 tags=[a, b] loc=w1 2 3",
            "arena delete d1 -loc w1 2 3          | delete name=d1 tags=null loc=w1 2 3",
            "arena resize -tags a b 5             | resize size=5 tags=[a, b] loc=null",
            "arena resize -loc w1 2 5             | resize size=5 tags=null loc=w1 2",
            "arena resize -loc w1 2 3 5           | resize size=5 tags=null loc=w1 2 3",
            "arena resize 5 -loc w1 2 3           | resize size=5 tags=null loc=w1 2 3",
            "team remove -members a b red         | remove name=red members=[a, b]",
            "team remove red -members a b         | remove name=red members=[a, b]",
            "team remove -members a b remove      | remove name=remove members=[a, b]",
            "ban list 1 -tags a b                 | list page=1 tags=[a, b] n=null",
            "wall paint -tags a b 5 x             | paint shade=5 mode=x loc=null tags=[a, b]",
            "wall paint -loc w1 2 3 x             | paint shade=3 mode=x loc=w1 2 tags=null",
            "guild rank set -tags a b 5           | set level=5 tags=[a, b]",
            "guild rank vip -tags a b             | RANK rank=vip tags=[a, b]",
            "guild rank -tags a b vip             | RANK rank=vip tags=[a, b]",
            "box clear -tags a b                  | clear tags=[a, b]",
            "box -tags a b clear                  | clear tags=[a, b]",
            "box -tags a b blue                   | BOX name=blue tags=[a, b]",
            "box blue -tags a b                   | BOX name=blue tags=[a, b]",
            "zone north mark -tags a b c well     | mark zone=north spot=well tags=[a, b, c]",
            "zone north mark well red -tags a b   | mark zone=north spot=well color=red tags=[a, b]",
            // The argument of the outer command has the same name, but does not stand in for the missing one.
            "team red remove -members a b c       | remove name=c members=[a, b]",
            // Not a subcommand at that place.
            "arena spawn -tags a delete d1        | ARENA name=spawn tags=[a, delete, d1] loc=null",
            "arena spawn -tags a b                | ARENA name=spawn tags=[a, b] loc=null",
            "team red -members a b                | TEAM name=red members=[a, b]"
    })
    void theOuterCommandDoesNotRunInsteadOfASubcommand(String line, String expected) {
        assertHandled(line, expected);
    }

    /** As with a value of one token, the outer command still gets a flag that the subcommand does not know. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "arena list -tags a b                 | ARENA name=list tags=[a, b] loc=null",
            "arena list -loc w1 2 3               | ARENA name=list tags=null loc=w1 2 3",
            "kit list -tags a b                   | target=list tags=[a, b]",
            // The arena command does not accept a flag before its subcommands.
            "arena -tags a b delete               | ARENA name=delete tags=[a, b] loc=null"
    })
    void theOuterCommandRunsIfTheSubcommandDoesNotKnowTheFlag(String line, String expected) {
        assertHandled(line, expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // The flag takes just the token it declares, so there is nothing to retry.
            "ban list 1 2 -tags a", "ban info bob 1 2 -tags a", "ban list 1 2", "ban list 1 2 -n 5", "ban list 1 2 -tags a -n 5",
            "ban list 1 2 -tags a b", "ban info bob 1 2 -tags a b",
            // One of the counts gives the subcommand its argument, but then something is left over.
            "arena resize -tags a 5 b", "arena resize -loc w1 2 3 4 5", "arena delete -loc w1 2 3 4 5",
            // The subcommand knows the flag, but its argument is no number with any of the counts.
            "arena resize -tags a x", "arena resize -tags a b x", "wall paint -tags a b x", "wall paint x -tags a b", "wall paint x -loc w1 2 3",
            // The flag before the subcommand is not accepted.
            "arena -loc w1 delete -tags a b d1", "arena -tags a b resize -loc w1 5",
            "guild rank set -tags a x", "guild rank set -tags a b x"
    })
    void aLineOfASubcommandIsRejectedInsteadOfRunningTheOuterCommand(String line) {
        assertThat(run(line).hasFailed()).as("handled: %s", handled).isTrue();
        assertThat(handled).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "arena delete -tags a b     | delete name=  | d1 d2 t1 t2",
            "arena delete -loc w1 2     | delete name=  | d1 d2 world",
            "arena resize -tags a b     | resize size=  | 5 10",
            "arena resize -loc w1 2     | resize size=  | 5 10",
            "arena resize -loc w1 2 3   | resize size=  | 5 10",
            "arena resize -tags a       | resize size=  | 5 10",
            "arena spawn -tags a b      | ARENA name=spawn | t1 t2"
    })
    void anOfferedArgumentRunsTheCommandItBelongsTo(String line, String handledBy, String arguments) {
        assertThat(complete(line + " ")).contains(arguments.split(" "));
        for (String argument : arguments.split(" ")) {
            handled.clear();
            assertThat(run(line + " " + argument).getError()).isNull();
            assertThat(handled).singleElement().asString().startsWith(handledBy);
        }
    }

    /** What only the outer command could take is not offered. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "arena delete -tags a b     | -loc d1 d2 t1 t2",
            "arena resize -loc w1 2 3 5 | -tags",
            "ban list 1 2 -tags a       | -tags -n",
            "ban list 1 2 -tags a b     | -tags -n"
    })
    void completionStaysInTheSubcommand(String line, String expected) {
        assertThat(complete(line + " ")).containsExactly(expected.split(" "));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "mk spawn -tags a b nether -fast        | name=spawn world=nether tags=[a, b] exact=null fast=true",
            "mk spawn -tags a nether -exact 1 2 3   | name=spawn world=nether tags=[a] exact=<1 2 3> fast=false",
            "mk -tags a b spawn nether -fast        | name=spawn world=nether tags=[a, b] exact=null fast=true",
            "mk spawn nether -exact 1 2 3 -tags a b | name=spawn world=nether tags=[a, b] exact=<1 2 3> fast=false",
            "mk spawn -tags a b nether              | name=spawn tags=[a, b, nether]"
    })
    void anOverloadHasToKnowEveryTypedFlag(String line, String expected) {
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
            // The name of a subcommand is an argument of the outer command if the subcommand misses its own.
            "arena delete -tags a           | ARENA name=delete tags=[a] loc=null",
            "arena delete -loc w1           | ARENA name=delete tags=null loc=w1",
            "arena list -tags a             | ARENA name=list tags=[a] loc=null",
            "team remove -members a         | TEAM name=remove members=[a]",
            "team red remove -members a     | remove name=null members=[a]",
            "team -members a b remove -members c | remove name=null members=[c]",
            "zone north mark well -tags a b | mark zone=north spot=well color=b tags=[a]",
            "zone north mark -tags a b well | mark zone=north spot=b color=well tags=[a]",
            "team -members a b remove red   | remove name=red members=[a]",
            "ban limit x -tags a            | BAN player=limit reason=x tags=[a] n=null",
            "ban limit x -tags a b          | BAN player=limit reason=x b tags=[a] n=null",
            "ban limit -tags a b 5          | BAN player=limit reason=b 5 tags=[a] n=null",
            "ban info -tags a b bob         | BAN player=info reason=b bob tags=[a] n=null",
            "wall paint -tags a x           | WALL name=paint mode=x loc=null tags=[a]",
            "wall paint x -loc w1           | WALL name=paint mode=x loc=w1 tags=null",
            "wrap -maybe home               | maybe=home later=null words=null",
            "wrap -later 1 2                | maybe=null later=(1 2) words=null",
            "wrap -words a                  | maybe=null later=null words=[a]",
            "cfg -tags a set home           | set name=home exact=null ids=null words=null force=false",
            "cfg -tags a set home -ids 1    | set name=home exact=null ids=[1] words=null force=false",
            "cfg -tags a set -ids 3         | set name=null exact=null ids=[3] words=null force=false",
            "cfg -tags a set -force         | set name=null exact=null ids=null words=null force=true",
            "cfg -tags a list               | list",
            "kit -tags a list               | target=list tags=[a]",
            "mk spawn -tags a nether -fast  | name=spawn world=nether tags=[a] exact=null fast=true",
            "mk spawn -tags a b             | name=spawn world=b tags=[a] exact=null fast=false",
            // A flag that is repeated after another argument is ignored.
            "ride spawn -at 1 2 -at         | from=spawn to=2 at=1",
            "ride spawn -at 1 2 -at home    | from=spawn to=2 at=1",
            // A flag that only the subcommand knows is an ordinary word.
            "cfg -at -exact -tags a         | tags=[a] at=-exact dry=false"
    })
    void aLineThatMatchesWithTheDeclaredCountsKeepsItsMeaning(String line, String expected) {
        assertHandled(line, expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ef bob -at home extra", "ef bob -at 1 2 3", "ef -at 1 2 bob extra", "ef bob -at=1 2", "home -block 1 2", "home -block=1 2 3 4",
            "area spawn -block 1 2 3 4", "area spawn -exact 1 2 3 4", "area spawn -exact 1 2 x", "tag bob -ids 1 2 x", "wrap -words a b",
            // The subcommand needs its name, does not know the flag, or gets too much; the outer command must not run instead.
            "cfg -tags a set", "cfg -tags a b set", "cfg -tags a set home extra", "cfg -tags a b set home -dry", "cfg set home -words a -dry",
            // Only the overload with a world knows the flag, and only the one without a world has the type.
            "mk spawn -exact 1 2 3", "over -at 1 2 3 spawn",
            // A value of several tokens is no reason to ignore a repeated flag, or to take a flag for a value.
            "ride spawn -at 1 2 nether -at 3 4", "ride spawn -at 1 2 nether -at", "warp spawn -at 1 2 nether -at 3 4", "cfg -at -exact -tags a b"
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
            "tag bob -tags a b     | -ids -silent red blue",
            "tag bob -ids 1        | -tags -silent 10 20",
            // Past a word that is no number, the value has ended.
            "tag -ids 1 bob        | -tags -silent",
            "tag -ids 1 2 bob      | -tags -silent",
            "tp bob -ids 1 5m      | -spot -color -nums",
            // A greedy type may still read a single token.
            "tp bob -spot world;1;2      | -color -ids -nums",
            "tp bob -spot world;1;2 fast | -color -ids -nums",
            // Nothing tells whether this value is wrong or unfinished.
            "tp bob -color 12      | -spot -ids -nums red",
            "tag bob -ids x        | -tags -silent 10 20",
            // The subcommand is read, not swallowed.
            "cfg -tags a set home -exact 1   | ~",
            "cfg -tags a b set home -exact 1 | ~",
            "cfg -tags a set home  | -exact -ids -words -force",
            "cfg -tags a b set     | home -exact -ids -words -force",
            // Here -exact is the value of -at, not a flag.
            "cfg -at -exact set    | home -exact -ids -words -force",
            "cfg -at -exact set home         | -exact -ids -words -force",
            "cfg -tags a add       | lamp",
            "cfg -tags a b add     | lamp",
            "cfg -tags a add lamp -tags c    | blue",
            "mk spawn -tags a b -fast        | -exact nether"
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

    @Test
    void repeatedWalksDoNotParseTheOtherArgumentsAgain() {
        String numbers = " 1 2 3 4 5 6 7 8 9 10 11 12";

        assertThat(run("tp nobody -ids" + numbers + " -nums" + numbers).hasFailed()).isTrue();
        assertThat(accountLookups).isLessThanOrEqualTo(2);

        accountLookups = 0;
        complete("tp bob -ids" + numbers + " -nums" + numbers + " ");
        assertThat(accountLookups).isLessThanOrEqualTo(2);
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
