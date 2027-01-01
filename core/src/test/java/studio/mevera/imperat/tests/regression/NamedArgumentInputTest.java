package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.InheritedArg;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.ParseOrder;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.Processor;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.annotations.types.Values;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.ArgumentBuilder;
import studio.mevera.imperat.command.arguments.Either;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.ExecutionResult;
import studio.mevera.imperat.context.NamedArgumentInput;
import studio.mevera.imperat.context.ParsedArgument;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.exception.InvalidSyntaxException;
import studio.mevera.imperat.exception.PermissionDeniedException;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;
import studio.mevera.imperat.tests.parameters.TriCoord;
import studio.mevera.imperat.tests.parameters.TriCoordArgumentType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Input that arrives by argument name binds by that name, and its text is never read as command syntax. */
@DisplayName("Named argument input")
class NamedArgumentInputTest {

    private final List<Object> received = new ArrayList<>();
    private final List<String> parsed = new ArrayList<>();
    private String denied = "";

    private final TestImperat imperat = TestImperatConfig.builder()
                                                .permissionChecker((source, permission) -> !denied.equals(permission))
                                                .argType(TriCoord.class, new TriCoordArgumentType())
                                                .argType(Color.class, new ColorArgument())
                                                .argType(Words.class, new WordsArgument())
                                                .argType(Quote.class, new QuoteArgument())
                                                .argType(Money.class, new MoneyArgument())
                                                .argType(Tip.class, new TipArgument())
                                                .argType(Tracked.class, new TrackedArgument())
                                                .build();

    // ---------------------------------------------------------------- how each kind of type reads its value

    @Test
    void wrappersOfAStringGetTheWholeText() {
        imperat.registerCommand(new Wrapped());

        run("wrapped", Map.of("maybe", "a  \"b\"", "either", "5 apples", "later", "c \"d e\""));
        run("wrapped", Map.of("maybe", "\"a b\"", "either", "5", "later", "\"d e\""));

        assertThat(received).containsExactly(
                "a  \"b\"", "5 apples", "c \"d e\"",
                "\"a b\"", 5, "\"d e\"");
    }

    @Test
    void containersReadOneElementPerWord() {
        imperat.registerCommand(new Containers());

        run("numbers", Map.of("values", " 1  -2 3 "));
        run("words", Map.of("values", "a  'b c' -d"));
        run("pairs", Map.of("values", "x,1  y,-2"));

        // An element cannot hold a space in a typed line either.
        assertThat(received).containsExactly(List.of(1, -2, 3), List.of("a", "b", "c", "-d"), Map.of("x", 1, "y", -2));
    }

    @Test
    void typesReadingTheCursorThemselvesGetTokensOrElseTheWholeText() {
        imperat.registerCommand(new Custom());

        run("custom", Map.of("words", "a \"b c\" d", "color", "dark red"));

        assertThat(received).containsExactly(new Words(List.of("a", "b c", "d")), new Color("dark red"));
    }

    @Test
    void aTypeReadingSeveralTokensFailsLikeInATypedLine() {
        imperat.registerCommand(new Payments());

        for (String amount : List.of("5 foo", "5 usd more", "x usd", "x")) {
            assertSameError("add", "amount", amount);
            assertSameError("tip", "amount", amount);
        }
        assertThat(execute("add", Map.of("amount", "5 foo")).getError()).hasMessage("unknown unit foo");
        assertThat(execute("add", Map.of("amount", "5 usd more")).getError()).isInstanceOf(InvalidSyntaxException.class);
        assertThat(received).isEmpty();

        run("add", Map.of("amount", "5 usd"));
        run("add", Map.of("amount", " 5 "));
        run("tip", Map.of("amount", "5 usd"));
        run("fee", Map.of("amount", "5 usd"));
        run("fee", Map.of("amount", "a lot"));

        assertThat(received).containsExactly(new Money(5, "usd"), new Money(5, "coins"), new Tip(5), new Money(5, "usd"), "a lot");
    }

    @Test
    void aTypeOfOneTokenFailsLikeInATypedLine() {
        imperat.registerCommand(new Paint());

        assertSameError("paint", "color", "blue");
        assertSameError("paint", "color", "light blue");
        run("paint", Map.of("color", "dark red"));

        assertThat(received).containsExactly(new Color("dark red"));
    }

    private void assertSameError(String command, String argument, String value) {
        var typed = imperat.execute(source(), command + " " + value).getError();
        var named = execute(command, Map.of(argument, value)).getError();

        assertThat(typed).as("typed %s", value).isNotNull();
        assertThat(named).as("named %s", value).isExactlyInstanceOf(typed.getClass()).hasMessage(typed.getMessage());
    }

    @Test
    void spacesAroundAValueOnlyBelongToText() {
        imperat.registerCommand(new Moods());
        imperat.registerCommand(new Initials());

        run("level", Map.of("level", " 7 "));
        run("nick", Map.of("name", " a "));
        run("later", Map.of("level", "8 "));
        run("initial", Map.of("letter", "x "));
        run("initial", Map.of("letter", " "));

        assertThat(received).containsExactly(7, " a ", 8, 'x', ' ');
    }

    @Test
    void aFixedNumberOfTokensHasToMatch() {
        imperat.registerCommand(new Teleport());

        run("tp", Map.of("to", "1  -2 3"));
        assertThat(received).hasToString("[TriCoord{1.0,-2.0,3.0}]");

        assertThat(execute("tp", Map.of("to", "1 2")).getError()).isInstanceOf(InvalidSyntaxException.class);
        assertThat(execute("tp", Map.of("to", "1 2 3 4")).getError()).isInstanceOf(InvalidSyntaxException.class);
    }

    @Test
    void greedyTextIsUnchangedUpToItsLimit() {
        imperat.registerCommand(new GreedyTexts());

        run("say", Map.of("text", " a  \"b\" -loud "));
        run("title", Map.of("text", "a  \"b\""));
        run("title", Map.of("text", "one two three four"));
        run("title", Map.of("text", " one  \"two  and\"  three   four"));

        assertThat(received).containsExactly(
                " a  \"b\" -loud ", "a  \"b\"", "one two three", "one  \"two  and\"  three");
    }

    /** Its own words stay separate tokens, whether or not the limit cuts the text. */
    @Test
    void aTypeReadingTheTypedTextFindsItsTokensAndTheTextLikeInATypedLine() {
        imperat.registerCommand(new Quotes());

        for (String text : List.of("by \"a  b\"  c  d", "by  a b c d", "by \"a  b\"  c", "by  \"a\"", "by")) {
            for (String command : List.of("quote", "short-quote")) {
                received.clear();
                var typed = imperat.execute(source(), command + " " + text);
                var named = execute(command, Map.of("quote", text));

                assertThat(typed.getError()).isNull();
                assertThat(named.getError()).isNull();
                assertThat(received).as("%s %s", command, text).hasSize(2);
                assertThat(received.get(1)).as("%s %s", command, text).isEqualTo(received.get(0));
                assertThat(rawInput(named, "quote")).isEqualTo(rawInput(typed, "quote"));
            }
        }

        received.clear();
        run("short-quote", Map.of("quote", "by \"a  b\"  c  d"));
        run("quote", Map.of("quote", " by \"a  b\"  c  d "));
        assertThat(received).containsExactly(new Quote("by", "\"a  b\"  c"), new Quote("by", "\"a  b\"  c  d"));
    }

    @Test
    void theRawInputOfACutTextIsWhatTheTypeRead() {
        imperat.registerCommand(new GreedyTexts());

        assertThat(rawInput(execute("title", Map.of("text", " one  \"two  and\"  three   four")), "text"))
                .isEqualTo("one  \"two  and\"  three");
        assertThat(rawInput(execute("heading", Map.of("words", "one  \"two\"  three   four")), "words")).isEqualTo("one two three");
        assertThat(received).containsExactly("one  \"two  and\"  three", new Words(List.of("one", "two", "three")));
    }

    private static String rawInput(ExecutionResult<TestCommandSource> result, String argument) {
        return result.getExecutionContext().getParsedArgument(argument).getArgumentRawInput();
    }

    // ---------------------------------------------------------------- empty values

    @Test
    void anEmptyTextIsAValue() {
        imperat.registerCommand(new Wrapped());
        imperat.registerCommand(new Moods());

        run("wrapped", Map.of("maybe", "", "either", "", "later", ""));
        run("nick", Map.of("name", ""));

        assertThat(received).containsExactly("", "", "", "");
    }

    @Test
    void anEmptyValueForAnOptionalArgumentIsStillCheckedLikeInput() {
        imperat.registerCommand(new Moods());

        assertThat(execute("mood", Map.of("mood", "")).getError()).as("rejected by @Values").isNotNull();
        assertThat(execute("mood", Map.of("level", "")).getError()).as("not a number").isNotNull();
        assertThat(received).isEmpty();
    }

    @Test
    void anEmptyTypedTokenIsStillRefused() {
        imperat.registerCommand(new Moods());

        assertThat(imperat.execute(source(), "nick \"\"").getError()).hasMessageContaining("Input is empty");
    }

    // ---------------------------------------------------------------- flags

    @Test
    void flagsBindByNameWhateverTheirValueLooksLike() {
        imperat.registerCommand(new Flags());

        run("flags", Map.of("silent", "true", "reason", "-silent \"x\"", "at", "1 2 3"));
        run("flags", Map.of("SILENT", "false", "count", "4"));

        assertThat(received).containsExactly(
                "note=none count=1 silent=true reason=-silent \"x\" at=" + new TriCoord(1, 2, 3),
                "note=none count=4 silent=false reason=null at=null");
    }

    @Test
    void aRejectedFlagValueReportsTheReasonOfItsType() {
        imperat.registerCommand(new Flags());

        assertThat(execute("flags", Map.of("at", "a b c")).getError()).hasMessage("Coordinates must be numbers: 'a b c'");
        assertThat(execute("flags", Map.of("at", "1 2")).getError()).isInstanceOf(InvalidSyntaxException.class);
    }

    @Test
    void theRawInputIsTheTextThatWasRead() {
        imperat.registerCommand(new RawInputs());

        var result = execute("raw", Map.of("to", "1  2 3", "text", " a  b", "level", " 4", "silent", "true", "reason", "x  y"));
        assertThat(result.getError()).isNull();

        var context = result.getExecutionContext();
        assertThat(context.getParsedArguments()).extracting(ParsedArgument::getArgumentRawInput).containsExactly("1 2 3", " a  b", "4");
        assertThat(context.getFlag("silent")).hasValueSatisfying(flag -> {
            assertThat(flag.getFlagRawInput()).isEqualTo("-silent");
            assertThat(flag.getArgumentRawInput()).isEqualTo("-silent");
        });
        assertThat(context.getFlag("reason")).hasValueSatisfying(flag -> assertThat(flag.getArgumentRawInput()).isEqualTo("x  y"));
    }

    // ---------------------------------------------------------------- parsing only what is needed

    @Test
    void aValueIsParsedOnceHoweverFarItsPathwayGoes() {
        imperat.registerCommand(new Trail());

        run("trail", Map.of("a", "1", "b", "2", "c", "3", "seen", "x", "with", "y"));
        run("trail", List.of("list"), Map.of("owner", "z", "page", "2"));

        assertThat(parsed).containsExactly("x", "y", "z");
        assertThat(received).containsExactly("1 2 3 x y", "z page 2");
    }

    @Test
    void aFailedValueIsParsedOnceToo() {
        imperat.registerCommand(new Trail());

        assertThat(execute("trail", Map.of("a", "1", "b", "2", "c", "3", "seen", "bad")).getError()).hasMessage("rejected bad");
        assertThat(execute("trail", Map.of("a", "1", "b", "2", "c", "3", "with", "bad")).getError()).hasMessage("rejected bad");
        assertThat(execute("trail", List.of("list"), Map.of("owner", "bad", "page", "2")).getError()).hasMessage("rejected bad");

        assertThat(parsed).containsExactly("bad", "bad", "bad");
        assertThat(received).isEmpty();
    }

    @Test
    void onlyThePathwayThatRunsParsesAValueOthersCouldTakeToo() {
        imperat.registerSimpleCommand(
                Command.create(imperat, "shared")
                        .pathway(shared("number", Argument.requiredInt("a"), Argument.optional("seen", new TrackedArgument())))
                        .pathway(shared("noted", Argument.requiredInt("a"), Argument.optionalText("note"),
                                Argument.optional("seen", new TrackedArgument())))
                        .pathway(shared("text", Argument.requiredText("a"), Argument.optional("seen", new TrackedArgument())))
                        .build());

        run("shared", Map.of("a", "1", "seen", "x"));
        run("shared", Map.of("a", "1", "seen", "y", "note", "n"));
        run("shared", Map.of("a", "one", "seen", "z"));

        assertThat(received).containsExactly("number", "noted", "text");
        assertThat(parsed).containsExactly("x", "y", "z");
    }

    @Test
    void aValueOnePathwayRefusesIsOfferedToTheNext() {
        imperat.registerSimpleCommand(
                Command.create(imperat, "next")
                        .pathway(shared("numbers", Argument.requiredInt("a"), Argument.optionalInt("b")))
                        .pathway(shared("texts", Argument.requiredText("a"), Argument.optionalText("b")))
                        .build());

        run("next", Map.of("a", "1", "b", "2"));
        run("next", Map.of("a", "1", "b", "two"));
        run("next", Map.of("a", "one", "b", "2"));

        assertThat(received).containsExactly("numbers", "texts", "texts");
    }

    @Test
    void namesThatDoNotFitAreNotParsedAtAll() {
        imperat.registerCommand(new Trail());

        assertThat(execute("trail", Map.of("a", "1", "seen", "x", "page", "2")).getError()).isInstanceOf(InvalidSyntaxException.class);

        assertThat(parsed).isEmpty();
    }

    @SafeVarargs
    private CommandPathway.Builder<TestCommandSource> shared(String name, ArgumentBuilder<TestCommandSource, ?>... arguments) {
        return CommandPathway.<TestCommandSource>builder().arguments(arguments).execute((source, ctx) -> received.add(name));
    }

    // ---------------------------------------------------------------- selecting a pathway

    @Test
    void theNamesSelectTheOverload() {
        imperat.registerSimpleCommand(overloads());

        run("pick", Map.of("a", "1"));
        run("pick", Map.of("a", "1", "b", "x y"));
        run("pick", Map.of("a", "one"));
        run("pick", Map.of("c", "2"));

        assertThat(received).containsExactly("number 1", "number 1 with x y", "text one", "optional 2");
    }

    @Test
    void namesNoPathwayTakesTogetherAreAnInvalidSyntaxWithTheClosestUsage() {
        imperat.registerSimpleCommand(overloads());

        assertThat(execute("pick", Map.of("a", "1", "c", "2")).getError())
                .isInstanceOfSatisfying(InvalidSyntaxException.class, error -> {
                    assertThat(error.getInvalidUsage()).startsWith("/pick ").contains("1").contains("2");
                    assertThat(error.getClosestUsage()).isNotNull();
                    assertThat(error.getClosestUsage().getArguments()).extracting(Argument::getName).startsWith("a");
                });
        assertThat(received).isEmpty();
    }

    @Test
    void aValueEveryPathwayRejectsReportsTheReasonOfItsType() {
        imperat.registerCommand(new Moods());

        var typed = imperat.execute(source(), "level x").getError();
        var named = execute("level", Map.of("level", "x")).getError();

        assertThat(named).isExactlyInstanceOf(typed.getClass()).isInstanceOf(CommandException.class).hasMessage(typed.getMessage());
    }

    private Command<TestCommandSource> overloads() {
        return Command.create(imperat, "pick")
                       .pathway(CommandPathway.<TestCommandSource>builder()
                                        .arguments(Argument.requiredInt("a"))
                                        .execute((source, ctx) -> received.add("number " + ctx.getArgument("a"))))
                       .pathway(CommandPathway.<TestCommandSource>builder()
                                        .arguments(Argument.requiredInt("a"), Argument.requiredText("b"))
                                        .execute((source, ctx) -> received.add(
                                                "number " + ctx.getArgument("a") + " with " + ctx.getArgument("b"))))
                       .pathway(CommandPathway.<TestCommandSource>builder()
                                        .arguments(Argument.requiredText("a"))
                                        .execute((source, ctx) -> received.add("text " + ctx.getArgument("a"))))
                       .pathway(CommandPathway.<TestCommandSource>builder()
                                        .arguments(Argument.optionalInt("c"))
                                        .execute((source, ctx) -> received.add("optional " + ctx.getArgument("c"))))
                       .build();
    }

    // ---------------------------------------------------------------- subcommands

    @Test
    void theWayToASubcommandMayLeadThroughArguments() {
        imperat.registerCommand(new Rank());

        run("rank", List.of("set"), Map.of("rank", "Vice Admin", "player", "bob"));
        run("rank", List.of("reset"), Map.of("rank", "Vice Admin", "hard", "true"));

        assertThat(received).containsExactly("Vice Admin set bob", "Vice Admin reset true");
    }

    @Test
    void aSubcommandBesideTheArgumentsOfItsParentStillGetsThem() {
        imperat.registerCommand(new Rank());

        run("rank", List.of("list"), Map.of("rank", "Vice Admin", "page", "2"));
        run("rank", List.of("list"), Map.of("page", "2"));

        assertThat(received).containsExactly("Vice Admin page 2", "null page 2");
    }

    @Test
    void aSubcommandThatIsAlsoARootRunsFromBoth() {
        imperat.registerCommand(new Market());

        run("market", List.of("item"), Map.of("id", "7"));
        run("market", List.of("item", "sell"), Map.of("price", "3"));
        run("item", Map.of("id", "7"));
        run("item", List.of("sell"), Map.of("price", "3"));

        assertThat(received).containsExactly("item 7", "sell 3", "item 7", "sell 3");
        assertThat(execute("item", List.of("buy"), Map.of()).getError()).isInstanceOf(InvalidSyntaxException.class);
    }

    /** The arguments of a pathway stay with it: no other pathway takes their values only to ignore them. */
    @Test
    void aValueBelongsOnlyToThePathwaysThatHaveItsArgument() {
        imperat.registerCommand(new Stats());

        for (String literal : List.of("reset", "wipe")) {
            run("stats", List.of(literal), Map.of());
            run("stats", List.of(literal), Map.of("player", "bob", "season", "3"));
            for (Map<String, String> partial : List.of(Map.of("player", "bob"), Map.of("season", "3"))) {
                assertThat(execute("stats", List.of(literal), partial).getError())
                        .as("%s %s", literal, partial).isInstanceOf(InvalidSyntaxException.class);
            }
        }

        assertThat(received).containsExactly("reset", "reset bob 3", "wipe", "wipe bob 3");
    }

    @Test
    void theOverloadWithTheOptionalArgumentGetsItsValue() {
        imperat.registerCommand(new Pages());
        imperat.registerCommand(new MorePages());

        run("pages", List.of("read"), Map.of("page", "2"));
        run("more", List.of("read"), Map.of("page", "2"));

        assertThat(received).containsExactly("page 2", "page 2");
    }

    @Test
    void aSubcommandDoesNotTakeTheArgumentsOfAPathwayBesideIt() {
        imperat.registerCommand(new Stats());

        run("stats", List.of("list"), Map.of("top", "5"));
        assertThat(execute("stats", List.of("list"), Map.of("player", "bob")).getError()).isInstanceOf(InvalidSyntaxException.class);
        assertThat(received).containsExactly("list 5");
    }

    @Test
    void aSubcommandAttachedBehindALiteralGetsTheArgumentsOnTheWay() {
        imperat.registerCommand(new Kits());

        run("kit", List.of("give", "undo"), Map.of("player", "bob"));
        run("kit", List.of("give", "undo"), Map.of("player", "bob", "amount", "2"));
        assertThat(execute("kit", List.of("give", "undo"), Map.of("player", "bob", "reason", "x")).getError())
                .isInstanceOf(InvalidSyntaxException.class);

        assertThat(received).containsExactly("undo bob null", "undo bob 2");
    }

    @Test
    void onlyTheNamedSubcommandRuns() {
        imperat.registerCommand(new Rank());

        // The values are no subcommand names, and a missing or unknown subcommand is not guessed.
        run("rank", Map.of("rank", "list"));
        assertThat(received).containsExactly("info list");

        assertThat(execute("rank", List.of("unknown"), Map.of("rank", "x")).getError()).isInstanceOf(InvalidSyntaxException.class);
        assertThat(execute("rank", Map.of("rank", "x", "player", "bob")).getError()).isInstanceOf(InvalidSyntaxException.class);
    }

    @Test
    void permissionsOfSubcommandsAndTheirArgumentsAreChecked() {
        imperat.registerCommand(new Rank());

        denied = "rank.warp";
        assertThat(execute("rank", List.of("warp"), Map.of()).getError()).isInstanceOf(PermissionDeniedException.class);
        assertThat(execute("rank", List.of("warp"), Map.of("warp", "x")).getError()).isInstanceOf(PermissionDeniedException.class);

        denied = "rank.warp.name";
        run("rank", List.of("warp"), Map.of());
        assertThat(execute("rank", List.of("warp"), Map.of("warp", "x")).getError()).isInstanceOf(PermissionDeniedException.class);

        assertThat(received).containsExactly("warp null");
    }

    // ---------------------------------------------------------------- the typed line

    @Test
    void theListShowsTheInputAsALine() {
        var input = NamedArgumentInput.of(List.of("set"), Map.of("Name", "a b"), List.of("set", "-x", "a b"));

        assertThat(input).containsExactly("set", "-x", "a b");
        assertThat(input.getOriginalRaw()).isEqualTo("set -x a b");
        assertThat(input.value("nAME")).isEqualTo("a b");
        assertThat(input.value("other")).isNull();
        assertThat(input.isRewritten()).isFalse();

        ArgumentInput copy = input.copy();
        copy.add("more");
        assertThat(copy).isInstanceOfSatisfying(NamedArgumentInput.class, named -> assertThat(named.isRewritten()).isTrue());
        assertThat(input.isRewritten()).isFalse();
    }

    @Test
    void aProcessorMayRewriteTheLine() {
        imperat.registerCommand(new Rewriting());

        run("rewrite", Map.of("first", "a b", "second", "2"));
        run("rewrite", Map.of("first", "swap", "second", "2"));

        assertThat(received).containsExactly("a b 2", "swapped 3");
    }

    @Test
    void asyncExecutionBindsTheSameWay() {
        imperat.registerCommand(new Moods());

        var result = imperat.executeAsync(context("mood", List.of(), Map.of("level", "3"))).toCompletableFuture().join();

        assertThat(result.getError()).isNull();
        assertThat(received).containsExactly("calm 3");
    }

    // ---------------------------------------------------------------- running

    private void run(String command, Map<String, String> values) {
        run(command, List.of(), values);
    }

    private void run(String command, List<String> path, Map<String, String> values) {
        assertThat(execute(command, path, values).getError()).isNull();
    }

    private ExecutionResult<TestCommandSource> execute(String command, Map<String, String> values) {
        return execute(command, List.of(), values);
    }

    private ExecutionResult<TestCommandSource> execute(String command, List<String> path, Map<String, String> values) {
        return imperat.execute(context(command, path, values));
    }

    private CommandContext<TestCommandSource> context(String command, List<String> path, Map<String, String> values) {
        List<String> line = new ArrayList<>(path);
        values.keySet().stream().sorted().map(values::get).forEach(line::add);
        return imperat.config().getContextFactory().createContext(
                imperat, source(), imperat.getCommand(command), command, NamedArgumentInput.of(path, values, line));
    }

    private static TestCommandSource source() {
        return new TestCommandSource(System.out);
    }

    // ---------------------------------------------------------------- types and commands

    record Color(String name) {

    }

    /** Reads one token through the cursor, so a typed colour of two words needs quotes. */
    static final class ColorArgument extends ArgumentType<TestCommandSource, Color> {

        @Override
        public Color parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull Cursor<TestCommandSource> cursor) throws CommandException {
            String name = cursor.next();
            if (!name.equals("dark red")) {
                throw new CommandException("unknown color " + name);
            }
            return new Color(name);
        }
    }

    record Money(int amount, String unit) {

    }

    /** Reads a number, then a unit if there is one. */
    static final class MoneyArgument extends ArgumentType<TestCommandSource, Money> {

        @Override
        public Money parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull Cursor<TestCommandSource> cursor) throws CommandException {
            int amount = amount(cursor.next());
            if (!cursor.hasNext()) {
                return new Money(amount, "coins");
            }
            String unit = cursor.next();
            if (!unit.equals("usd")) {
                throw new CommandException("unknown unit " + unit);
            }
            return new Money(amount, unit);
        }
    }

    record Tip(int amount) {

    }

    /** Looks at the next token and only takes it if it is a unit, so what is left over belongs to nobody. */
    static final class TipArgument extends ArgumentType<TestCommandSource, Tip> {

        @Override
        public Tip parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull Cursor<TestCommandSource> cursor) throws CommandException {
            int amount = amount(cursor.next());
            if ("usd".equals(cursor.peek())) {
                cursor.next();
            }
            return new Tip(amount);
        }
    }

    private static int amount(String text) throws CommandException {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new CommandException("not a number " + text);
        }
    }

    record Tracked(String text) {

    }

    /** Remembers every value it is asked to parse. */
    final class TrackedArgument extends SimpleArgumentType<TestCommandSource, Tracked> {

        @Override
        public Tracked parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull String input) throws CommandException {
            parsed.add(input);
            if (input.equals("bad")) {
                throw new CommandException("rejected " + input);
            }
            return new Tracked(input);
        }
    }

    record Words(List<String> words) {

    }

    record Quote(String verb, String text) {

    }

    /** Takes its first word as a token, and the rest as it was typed. */
    private static final class QuoteArgument extends ArgumentType<TestCommandSource, Quote> {

        @Override
        public Quote parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull Cursor<TestCommandSource> cursor) {
            return new Quote(cursor.next(), cursor.collectRemainingAsTyped());
        }

        @Override
        public boolean isGreedy(Argument<TestCommandSource> argument) {
            return true;
        }

        @Override
        public boolean readsTextAsTyped(@NotNull Argument<TestCommandSource> argument) {
            return true;
        }
    }

    /** Reads as many tokens as there are. */
    static final class WordsArgument extends ArgumentType<TestCommandSource, Words> {

        @Override
        public Words parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull Cursor<TestCommandSource> cursor) {
            List<String> words = new ArrayList<>();
            while (cursor.hasNext()) {
                words.add(cursor.next());
            }
            return new Words(words);
        }
    }

    @RootCommand("wrapped")
    public final class Wrapped {

        @Execute
        public void run(
                TestCommandSource source,
                @Named("either") Either<Integer, String> either,
                @Named("later") CompletableFuture<String> later,
                @Named("maybe") java.util.Optional<String> maybe
        ) {
            received.add(maybe.orElse(null));
            received.add(either.getPrimary().<Object>map(number -> number).orElseGet(() -> either.getFallback().orElseThrow()));
            received.add(later.join());
        }
    }

    public final class Containers {

        @RootCommand("numbers")
        public void numbers(TestCommandSource source, @Named("values") int[] values) {
            received.add(Arrays.stream(values).boxed().toList());
        }

        @RootCommand("words")
        public void words(TestCommandSource source, @Named("values") List<String> values) {
            received.add(List.copyOf(values));
        }

        @RootCommand("pairs")
        public void pairs(TestCommandSource source, @Named("values") Map<String, Integer> values) {
            received.add(Map.copyOf(values));
        }
    }

    @RootCommand("custom")
    public final class Custom {

        @Execute
        public void run(TestCommandSource source, @Named("words") Words words, @Named("color") Color color) {
            received.add(words);
            received.add(color);
        }
    }

    public final class Payments {

        @RootCommand("add")
        public void add(TestCommandSource source, @Named("amount") Money amount) {
            received.add(amount);
        }

        @RootCommand("tip")
        public void tip(TestCommandSource source, @Named("amount") Tip amount) {
            received.add(amount);
        }

        @RootCommand("fee")
        public void fee(TestCommandSource source, @Named("amount") Either<Money, String> amount) {
            received.add(amount.getPrimary().<Object>map(money -> money).orElseGet(() -> amount.getFallback().orElseThrow()));
        }
    }

    @RootCommand("paint")
    public final class Paint {

        @Execute
        public void run(TestCommandSource source, @Named("color") Color color) {
            received.add(color);
        }
    }

    public final class Initials {

        @RootCommand("initial")
        public void initial(TestCommandSource source, @Named("letter") char letter) {
            received.add(letter);
        }

        @RootCommand("later")
        public void later(TestCommandSource source, @Named("level") CompletableFuture<Integer> level) {
            received.add(level.join());
        }
    }

    @RootCommand("raw")
    public final class RawInputs {

        @Execute
        public void run(
                TestCommandSource source,
                @Named("to") TriCoord to,
                @Named("text") String text,
                @Named("level") int level,
                @Switch("silent") boolean silent,
                @Flag("reason") String reason
        ) {
            received.add(text);
        }
    }

    @RootCommand("trail")
    public final class Trail {

        @Execute
        public void run(
                TestCommandSource source,
                @Named("a") String a,
                @Named("b") String b,
                @Named("c") String c,
                @Named("seen") @Optional Tracked seen,
                @Flag("with") Tracked with
        ) {
            received.add(a + " " + b + " " + c + " " + seen.text() + " " + with.text());
        }

        @Execute
        public void owner(TestCommandSource source, @Named("owner") Tracked owner) {
            received.add(owner.text());
        }

        @SubCommand("list")
        public void list(TestCommandSource source, @InheritedArg @Named("owner") Tracked owner, @Named("page") int page) {
            received.add(owner.text() + " page " + page);
        }
    }

    /** The pathway makes {@code item} a root command too, whose tree stays a part of the tree of {@code market}. */
    @RootCommand("market")
    public final class Market {

        @SubCommand("item")
        public final class Item {

            @Execute
            public void show(TestCommandSource source, @Named("id") int id) {
                received.add("item " + id);
            }

            @PathwayCommand("item sell <price>")
            public void sell(TestCommandSource source, @Named("price") int price) {
                received.add("sell " + price);
            }
        }
    }

    @RootCommand("stats")
    public final class Stats {

        @PathwayCommand("stats <player> show")
        public void show(TestCommandSource source, @Named("player") String player) {
            received.add("show " + player);
        }

        @PathwayCommand("stats reset")
        public void reset(TestCommandSource source) {
            received.add("reset");
        }

        @PathwayCommand("stats reset <player> <season>")
        public void reset(TestCommandSource source, @Named("player") String player, @Named("season") int season) {
            received.add("reset " + player + " " + season);
        }

        @PathwayCommand("stats wipe")
        public void wipe(TestCommandSource source) {
            received.add("wipe");
        }

        @PathwayCommand("stats wipe <player> <season>")
        public void wipe(TestCommandSource source, @Named("player") String player, @Named("season") int season) {
            received.add("wipe " + player + " " + season);
        }

        @SubCommand("list")
        public void list(TestCommandSource source, @Named("top") @Optional Integer top) {
            received.add("list " + top);
        }
    }

    public final class Pages {

        @PathwayCommand("pages read")
        @ParseOrder(1)
        public void read(TestCommandSource source) {
            received.add("all");
        }

        @PathwayCommand("pages read [page]")
        @ParseOrder(2)
        public void read(TestCommandSource source, @Named("page") @Optional Integer page) {
            received.add("page " + page);
        }
    }

    public final class MorePages {

        @PathwayCommand("more read [page]")
        @ParseOrder(1)
        public void read(TestCommandSource source, @Named("page") @Optional Integer page) {
            received.add("page " + page);
        }

        @PathwayCommand("more read")
        @ParseOrder(2)
        public void read(TestCommandSource source) {
            received.add("all");
        }
    }

    @RootCommand("kit")
    public final class Kits {

        @PathwayCommand("kit give <player> [amount]")
        @ParseOrder(1)
        public void give(TestCommandSource source, @Named("player") String player, @Named("amount") @Optional Integer amount) {
            received.add("give " + player + " " + amount);
        }

        @PathwayCommand("kit take <player> <reason>")
        @ParseOrder(2)
        public void take(TestCommandSource source, @Named("player") String player, @Named("reason") String reason) {
            received.add("take " + player + " " + reason);
        }

        @SubCommand(value = "undo", attachTo = "<player>")
        public final class Undo {

            @Execute
            public void undo(
                    TestCommandSource source,
                    @InheritedArg @Named("player") String player,
                    @InheritedArg @Named("amount") @Optional Integer amount
            ) {
                received.add("undo " + player + " " + amount);
            }
        }
    }

    @RootCommand("tp")
    public final class Teleport {

        @Execute
        public void run(TestCommandSource source, @Named("to") TriCoord to) {
            received.add(to);
        }
    }

    public final class GreedyTexts {

        @RootCommand("say")
        public void say(TestCommandSource source, @Named("text") @Greedy String text, @Switch("loud") boolean loud) {
            assertThat(loud).isFalse();
            received.add(text);
        }

        @RootCommand("title")
        public void title(TestCommandSource source, @Named("text") @Greedy(limit = 3) String text) {
            received.add(text);
        }

        @RootCommand("heading")
        public void heading(TestCommandSource source, @Named("words") @Greedy(limit = 3) Words words) {
            received.add(words);
        }
    }

    public final class Quotes {

        @RootCommand("quote")
        public void quote(TestCommandSource source, @Named("quote") @Greedy Quote quote) {
            received.add(quote);
        }

        @RootCommand("short-quote")
        public void shortQuote(TestCommandSource source, @Named("quote") @Greedy(limit = 3) Quote quote) {
            received.add(quote);
        }
    }

    public final class Moods {

        @RootCommand("nick")
        public void nick(TestCommandSource source, @Named("name") String name) {
            received.add(name);
        }

        @RootCommand("level")
        public void level(TestCommandSource source, @Named("level") int level) {
            received.add(level);
        }

        @RootCommand("mood")
        public void mood(
                TestCommandSource source,
                @Named("mood") @Default("calm") @Values({"calm", "angry"}) String mood,
                @Named("level") @Optional Integer level
        ) {
            received.add(mood + " " + level);
        }
    }

    @RootCommand("flags")
    public final class Flags {

        @Execute
        public void run(
                TestCommandSource source,
                @Named("note") @Default("none") String note,
                @Named("count") @Default("1") int count,
                @Switch({"silent", "s"}) boolean silent,
                @Flag({"reason", "r"}) String reason,
                @Flag("at") TriCoord at
        ) {
            received.add("note=" + note + " count=" + count + " silent=" + silent + " reason=" + reason + " at=" + at);
        }
    }

    @RootCommand("rank")
    public final class Rank {

        @Execute
        public void info(TestCommandSource source, @Named("rank") String rank) {
            received.add("info " + rank);
        }

        @SubCommand(value = "set", attachTo = "<rank>")
        public void set(TestCommandSource source, @InheritedArg @Named("rank") String rank, @Named("player") String player) {
            received.add(rank + " set " + player);
        }

        @SubCommand(value = "reset", attachTo = "<rank>")
        public void reset(TestCommandSource source, @InheritedArg @Named("rank") String rank, @Switch("hard") boolean hard) {
            received.add(rank + " reset " + hard);
        }

        @SubCommand("list")
        public void list(TestCommandSource source, @InheritedArg @Named("rank") String rank, @Named("page") int page) {
            received.add(rank + " page " + page);
        }

        @SubCommand("warp")
        @Permission("rank.warp")
        public final class Warp {

            @Execute
            public void warp(TestCommandSource source, @Named("warp") @Optional @Permission("rank.warp.name") String warp) {
                received.add("warp " + warp);
            }
        }
    }

    @RootCommand("rewrite")
    public final class Rewriting {

        @Processor
        public void swap(CommandContext<TestCommandSource> context) {
            if (context.arguments().getFirst().equals("swap")) {
                context.arguments().set(0, "swapped");
                context.arguments().set(1, "3");
            }
        }

        @Execute
        public void run(TestCommandSource source, @Named("first") String first, @Named("second") int second) {
            received.add(first + " " + second);
        }
    }
}
