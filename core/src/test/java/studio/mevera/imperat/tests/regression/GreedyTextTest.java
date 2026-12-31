package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.annotations.types.Values;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.command.arguments.type.GreedyArgumentType;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.ExecutionResult;
import studio.mevera.imperat.context.ParsedArgument;
import studio.mevera.imperat.exception.InvalidSyntaxException;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** A greedy string is the text of the line as it was typed, not the tokens put together again. */
@DisplayName("Greedy text")
class GreedyTextTest {

    private final List<Object> received = new ArrayList<>();
    private final TestImperat imperat = TestImperatConfig.builder()
                                                .argType(Shouting.class, new ShoutingType())
                                                .argType(Rest.class, new RestType())
                                                .argType(Block.class, new BlockType())
                                                .argType(Quote.class, new QuoteType())
                                                .build();

    // ---------------------------------------------------------------- the text as it was typed

    @ParameterizedTest
    @ValueSource(strings = {
            "hello",
            "hello world",
            "hello   \"world\"  it's",
            "\"hello world\"",
            "\"\"",
            "'a' 'b'",
            "\"a\"\"b\"c",
            "never \"closed  quote",
            "C:\\temp\\\\new  \\\"x\\\" \\",
            "\"she said \\\"hi\\\"  \\\\ \"",
            "tab\tand\t\ttab",
            "\u00e4\u00f6  \ud83d\ude00  \u4f60\u597d"
    })
    void isUnchangedWhicheverWayTheLineArrives(String text) {
        imperat.registerCommand(new Say());
        var say = imperat.getCommand("say");
        String[] words = text.split(" ");

        run(imperat.execute(source(), "say " + text));
        run(imperat.execute(source(), "say", text));
        run(imperat.execute(source(), "say", words));
        run(imperat.execute(source(), say, "say", words));
        run(imperat.executeAsync(source(), "say " + text).toCompletableFuture().join());
        run(imperat.executeAsync(source(), "say", text).toCompletableFuture().join());
        run(imperat.executeAsync(source(), "say", words).toCompletableFuture().join());
        run(imperat.executeAsync(source(), say, "say", words).toCompletableFuture().join());

        assertThat(received).hasSize(8).containsOnly(text);
    }

    @Test
    void spacesAroundTheTextDoNotBelongToIt() {
        imperat.registerCommand(new Say());

        run("say   hello  world  ");
        run(imperat.execute(source(), "say", " \t hello  world \t "));
        run(imperat.execute(source(), "say", new String[]{"", "", "hello", "", "world", "", ""}));

        assertThat(received).containsExactly("hello  world", "hello  world", "hello  world");
    }

    @Test
    void startsAfterTheArgumentsBeforeIt() {
        imperat.registerCommand(new Messages());

        run("msg \"John Doe\"  see  \"you\"");
        run("msg reply  to  \"John  Doe\"");
        run("msg \"Steve\"hello  there");

        assertThat(received).containsExactly(
                "John Doe", "see  \"you\"",
                "reply", "to  \"John  Doe\"",
                "Steve", "hello  there");
    }

    @Test
    void wrappersOfAStringGetTheSameText() {
        imperat.registerCommand(new Wrapped());

        run("maybe a  \"b  c\"  \\d");
        run("later a  \"b  c\"  \\d");
        run("maybe");

        assertThat(received).containsExactly("a  \"b  c\"  \\d", "a  \"b  c\"  \\d", java.util.Optional.empty());
    }

    // ---------------------------------------------------------------- where the text ends

    @Test
    void endsAtItsLimit() {
        imperat.registerCommand(new Limited());

        run("title one  \"two  and\"  three  four");
        run("title one  two");
        run("titled one  \"two  and\"  5");

        assertThat(received).containsExactly("one  \"two  and\"  three", "one  two", "one  \"two  and\"", 5);
    }

    @Test
    void endsBeforeTheArgumentsAfterIt() {
        imperat.registerCommand(new Followed());

        run("rate very  \"good  food\"  5");
        run("mail see  \"you  soon\"   Bob");

        assertThat(received).containsExactly("very  \"good  food\"", 5, "see  \"you  soon\"", "Bob");
    }

    @Test
    void endsWhereAFlagStarts() {
        imperat.registerCommand(new Shout());

        run("shout -loud  hello   \"big  world\"");
        run("shout hello   \"big  world\"  -loud");
        run("shout -loud hello   \"big  world\"  -to Bob");

        assertThat(received).containsExactly(
                "hello   \"big  world\"", true, null,
                "hello   \"big  world\"", true, null,
                "hello   \"big  world\"", true, "Bob");
    }

    @Test
    void aFlagInTheMiddleLeavesTheTokensAroundItJoined() {
        imperat.registerCommand(new Shout());

        run("shout hello   \"big  world\" -loud  there   you");
        run("shout hello   there -to Bob  \"big  world\"");

        assertThat(received).containsExactly(
                "hello big  world there you", true, null,
                "hello there big  world", false, "Bob");
    }

    @Test
    void whatOnlyLooksLikeAFlagBelongsToTheText() {
        imperat.registerCommand(new Shout());

        run("shout hello   -quiet  world  --  -5");

        assertThat(received).containsExactly("hello   -quiet  world  --  -5", false, null);
    }

    @Test
    void followsAFlagValueThatWasOnlyFoundInASecondWalk() {
        imperat.registerCommand(new Notes());

        run("note -at 1 2 3   dig  \"here\"");
        run("note dig  \"here\"   -at 1 2 3");

        assertThat(received).containsExactly(new Block("1 2 3"), "dig  \"here\"", new Block("1 2 3"), "dig  \"here\"");
    }

    // ---------------------------------------------------------------- what is not the typed text

    @Test
    void aDefaultIsNotTouched() {
        imperat.registerCommand(new Defaults());

        run("broadcast");
        run("broadcast  \"x\"  y ");

        assertThat(received).containsExactly(" a  \"b\" ", "\"x\"  y");
    }

    @Test
    void otherGreedyTypesStillGetTokens() {
        imperat.registerCommand(new Others());

        run("words a  \"b\"   'c'");
        run("array a  \"b\"   'c'");
        run("numbers 1  \"2\"   '3'");
        run("pairs a,1  \"b,2\"");
        run("shouting a  \"b\"   'c d'");
        run("rest a  \"b\"   'c d'");

        assertThat(received).containsExactly(
                List.of("a", "b", "c"), List.of("a", "b", "c"), List.of(1, 2, 3), Map.of("a", "1", "b", "2"),
                new Shouting("A B C D"), new Rest("a b c d"));
        assertThat(rawInput("words a  \"b\"   'c'", "words")).isEqualTo("a b c");
        assertThat(rawInput("rest a  \"b\"   'c d'", "rest")).isEqualTo("a b c d");
    }

    @Test
    void aSingleTokenIsStillUnquoted() {
        imperat.registerCommand(new Messages());

        run("nick \"John  Doe\"");

        assertThat(received).containsExactly("John  Doe");
    }

    @Test
    void aProcessorThatChangesTheInputDecidesTheText() {
        assertThat(processed("say a  \"b  c\"", input -> input.set(0, "x"))).isEqualTo("x b  c");
        assertThat(processed("say a  \"b  c\"", input -> input.add("d"))).isEqualTo("a b  c d");
        assertThat(processed("say a  \"b  c\"", input -> input.remove(0))).isEqualTo("b  c");
        assertThat(processed("say a  \"b  c\"", input -> input.replaceAll(String::toUpperCase))).isEqualTo("A B  C");
        assertThat(processed("say b  a", input -> input.sort(null))).isEqualTo("a b");
    }

    @Test
    void aProcessorThatOnlyLooksAtTheInputChangesNothing() {
        assertThat(processed("say a  \"b  c\"", input -> {
            assertThat(input).containsExactly("a", "b  c");
            assertThat(input.copy()).containsExactly("a", "b  c");
        })).isEqualTo("a  \"b  c\"");
        assertThat(processed("say a  \"b  c\"", input -> input.push(input.pop()))).isEqualTo("a  \"b  c\"");
    }

    // ---------------------------------------------------------------- what else tells about the input

    @Test
    void theRawInputIsTheTextToo() {
        imperat.registerCommand(new Say());
        imperat.registerCommand(new Wrapped());
        imperat.registerCommand(new Defaults());

        assertThat(rawInput("say a  \"b  c\" ", "message")).isEqualTo("a  \"b  c\"");
        assertThat(rawInput("maybe a  \"b  c\"", "text")).isEqualTo("a  \"b  c\"");
        assertThat(rawInput("later a  \"b  c\"", "text")).isEqualTo("a  \"b  c\"");
        assertThat(rawInput("broadcast", "text")).isNull();
    }

    @Test
    void validatorsSeeTheTextTheHandlerGets() {
        imperat.registerCommand(new Moods());

        run("mood very  happy");

        assertThat(imperat.execute(source(), "mood very happy").hasFailed()).isTrue();
        assertThat(imperat.execute(source(), "mood \"very  happy\"").hasFailed()).isTrue();
        assertThat(received).containsExactly("very  happy");
    }

    @Test
    void theTokensOfTheInputStayTheSame() {
        imperat.registerCommand(new Say());

        var context = run("say a  \"b  c\"").getExecutionContext();

        assertThat(context.arguments()).containsExactly("a", "b  c");
        assertThat(context.getRawArgument(1)).isEqualTo("b  c");
        assertThat(context.arguments().join(" ")).isEqualTo("a b  c");
    }

    @Test
    void aRejectedLineIsReportedAsBefore() {
        imperat.registerCommand(new Followed());

        var error = imperat.execute(source(), "rate very  \"good\"").getError();

        assertThat(error).isInstanceOf(InvalidSyntaxException.class);
        assertThat(((InvalidSyntaxException) error).getInvalidUsage()).isEqualTo("rate very good");
        assertThat(received).isEmpty();
    }

    // ---------------------------------------------------------------- reading the typed text elsewhere

    @Test
    void theInputTellsHowAnyOfItsArgumentsWereTyped() {
        ArgumentInput input = ArgumentInput.parse(" a  \"b  c\"\"d\"   e\\ ");
        assertThat(input).containsExactly("a", "b  c", "d", "e\\");

        for (ArgumentInput typed : List.of(input, input.copy(), input.copy().copy())) {
            assertThat(typed.textAsTyped(0, 4)).isEqualTo("a  \"b  c\"\"d\"   e\\");
            assertThat(typed.textAsTyped(1, 2)).isEqualTo("\"b  c\"");
            assertThat(typed.textAsTyped(2, 4)).isEqualTo("\"d\"   e\\");
            assertThat(typed.textAsTyped(4, 4)).isEmpty();
            assertThatThrownBy(() -> typed.textAsTyped(3, 5)).isInstanceOf(IndexOutOfBoundsException.class);
            assertThatThrownBy(() -> typed.textAsTyped(-1, 1)).isInstanceOf(IndexOutOfBoundsException.class);
        }
    }

    @Test
    void anInputThatIsNoLineJoinsItsArguments() {
        ArgumentInput byHand = ArgumentInput.of("x  \"y\"");
        byHand.addAll(List.of("a", "b  c"));

        assertThat(byHand.textAsTyped(0, 2)).isEqualTo("a b  c");
        assertThat(ArgumentInput.single("a  \"b\"").textAsTyped(0, 1)).isEqualTo("a  \"b\"");
        assertThat(ArgumentInput.empty().textAsTyped(0, 0)).isEmpty();
    }

    @Test
    void aCopyDoesNotLoseItsTextWhenTheOriginalChanges() {
        ArgumentInput input = ArgumentInput.parse("a  b");
        ArgumentInput copy = input.copy();
        input.set(1, "c");

        assertThat(input.textAsTyped(0, 2)).isEqualTo("a c");
        assertThat(copy.textAsTyped(0, 2)).isEqualTo("a  b");
        assertThat(input.copy().textAsTyped(0, 2)).isEqualTo("a c");
    }

    @Test
    void aCustomTypeCanReadTheTypedText() {
        imperat.registerCommand(new Quotes());

        run("quote by \"John  Doe\"   \"so  it\"  goes");

        assertThat(received).containsExactly(new Quote("by", "\"John  Doe\"   \"so  it\"  goes"));
        assertThat(rawInput("quote by  \"me\"", "quote")).isEqualTo("by  \"me\"");
    }

    @Test
    void aCursorKnowsTheTextOfEveryPart() {
        ArgumentInput input = ArgumentInput.parse("skipped a  'b'   c \"d\"");
        Cursor<TestCommandSource> cursor = Cursor.of(imperat.config().getContextFactory().createDummyContext(imperat), input, 1, 5);

        assertThat(cursor.slice(0, 4)).isEqualTo("a b c d");
        assertThat(cursor.textAsTyped(0, 3)).isEqualTo("a  'b'   c");
        assertThat(cursor.textAsTyped(2, 2)).isEmpty();
        assertThatThrownBy(() -> cursor.textAsTyped(0, 5)).isInstanceOf(IndexOutOfBoundsException.class);
        assertThat(cursor.position()).isZero();

        cursor.next();
        Cursor<TestCommandSource> split = cursor.split(2);
        assertThat(cursor.snapshot().collectRemainingAsTyped()).isEqualTo("\"d\"");
        assertThat(cursor.collectRemaining()).isEqualTo("d");
        assertThat(cursor.collectRemainingAsTyped()).isEmpty();
        assertThat(split.next()).isEqualTo("b");
        assertThat(split.textAsTyped(0, 2)).isEqualTo("'b'   c");
        assertThat(split.collectRemainingAsTyped()).isEqualTo("c");
        assertThat(split.hasNext()).isFalse();
        assertThatThrownBy(() -> split.split(1)).isInstanceOf(NoSuchElementException.class);
    }

    // ---------------------------------------------------------------- helpers

    /** The message {@code /say} gets when a processor of the command handles the input of {@code line} first. */
    private Object processed(String line, Consumer<ArgumentInput> processor) {
        TestImperat processing = TestImperatConfig.builder().build();
        processing.registerCommand(new Say());
        processing.getCommand("say").addPreProcessor(context -> processor.accept(context.arguments()));
        received.clear();
        var result = processing.execute(source(), line);
        assertThat(result.getError()).isNull();
        return received.getFirst();
    }

    private String rawInput(String line, String argument) {
        ParsedArgument<TestCommandSource> parsed = run(line).getExecutionContext().getParsedArgument(argument);
        assertThat(parsed).isNotNull();
        return parsed.getArgumentRawInput();
    }

    private ExecutionResult<TestCommandSource> run(String line) {
        return run(imperat.execute(source(), line));
    }

    private ExecutionResult<TestCommandSource> run(ExecutionResult<TestCommandSource> result) {
        assertThat(result.getError()).isNull();
        assertThat(result.hasFailed()).isFalse();
        return result;
    }

    private static TestCommandSource source() {
        return new TestCommandSource(System.out);
    }

    // ---------------------------------------------------------------- types

    record Shouting(String text) {

    }

    /** Gets its tokens through the convenience base class. */
    private static final class ShoutingType extends GreedyArgumentType<TestCommandSource, Shouting> {

        @Override
        public Shouting parse(@NotNull CommandContext<TestCommandSource> context,
                @NotNull Argument<TestCommandSource> argument, @NotNull String joinedInput) {
            return new Shouting(joinedInput.toUpperCase());
        }
    }

    record Rest(String text) {

    }

    /** Reads the cursor itself. */
    private static final class RestType extends ArgumentType<TestCommandSource, Rest> {

        @Override
        public Rest parse(@NotNull CommandContext<TestCommandSource> context,
                @NotNull Argument<TestCommandSource> argument, @NotNull Cursor<TestCommandSource> cursor) {
            return new Rest(cursor.collectRemaining());
        }

        @Override
        public boolean isGreedy(Argument<TestCommandSource> argument) {
            return true;
        }
    }

    record Quote(String verb, String text) {

    }

    /** Takes its first word as a token, and the rest as it was typed. */
    private static final class QuoteType extends ArgumentType<TestCommandSource, Quote> {

        @Override
        public Quote parse(@NotNull CommandContext<TestCommandSource> context,
                @NotNull Argument<TestCommandSource> argument, @NotNull Cursor<TestCommandSource> cursor) {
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

    record Block(String position) {

    }

    /** Three numbers, although the type does not declare that it reads more than one token. */
    private static final class BlockType extends ArgumentType<TestCommandSource, Block> {

        @Override
        public Block parse(@NotNull CommandContext<TestCommandSource> context,
                @NotNull Argument<TestCommandSource> argument, @NotNull Cursor<TestCommandSource> cursor) {
            String position = cursor.collectRemaining();
            if (!position.matches("\\d+ \\d+ \\d+")) {
                throw new IllegalArgumentException("not a block: " + position);
            }
            return new Block(position);
        }
    }

    // ---------------------------------------------------------------- commands

    @RootCommand("say")
    public final class Say {

        @Execute
        public void say(TestCommandSource source, @Named("message") @Greedy String message) {
            received.add(message);
        }
    }

    public final class Messages {

        @RootCommand("msg")
        public void message(TestCommandSource source, @Named("target") String target, @Named("message") @Greedy String message) {
            received.addAll(List.of(target, message));
        }

        @RootCommand("nick")
        public void nick(TestCommandSource source, @Named("name") String name) {
            received.add(name);
        }
    }

    public final class Wrapped {

        @RootCommand("maybe")
        public void maybe(TestCommandSource source, @Named("text") @Greedy @Optional java.util.Optional<String> text) {
            received.add(text != null && text.isPresent() ? text.get() : java.util.Optional.empty());
        }

        @RootCommand("later")
        public void later(TestCommandSource source, @Named("text") @Greedy CompletableFuture<String> text) {
            received.add(text.join());
        }
    }

    public final class Limited {

        @RootCommand("title")
        public void title(TestCommandSource source, @Named("text") @Greedy(limit = 3) String text) {
            received.add(text);
        }

        @RootCommand("titled")
        public void titled(TestCommandSource source, @Named("text") @Greedy(limit = 2) String text, @Named("size") int size) {
            received.addAll(List.of(text, size));
        }
    }

    public final class Followed {

        @RootCommand("rate")
        public void rate(TestCommandSource source, @Named("text") @Greedy(limit = 9) String text, @Named("stars") int stars) {
            received.addAll(List.of(text, stars));
        }

        @RootCommand("mail")
        public void mail(TestCommandSource source, @Named("text") @Greedy(limit = 9) String text, @Named("target") String target) {
            received.addAll(List.of(text, target));
        }
    }

    public final class Shout {

        @RootCommand("shout")
        public void shout(TestCommandSource source, @Named("text") @Greedy String text,
                @Switch("loud") boolean loud, @Flag("to") String target) {
            received.addAll(Arrays.asList(text, loud, target));
        }
    }

    public final class Notes {

        @RootCommand("note")
        public void note(TestCommandSource source, @Flag("at") Block at, @Named("text") @Greedy String text) {
            received.addAll(List.of(at, text));
        }
    }

    public final class Defaults {

        @RootCommand("broadcast")
        public void broadcast(TestCommandSource source, @Named("text") @Greedy @Default(" a  \"b\" ") String text) {
            received.add(text);
        }
    }

    public final class Others {

        @RootCommand("words")
        public void words(TestCommandSource source, @Named("words") List<String> words) {
            received.add(words);
        }

        @RootCommand("array")
        public void array(TestCommandSource source, @Named("words") String[] words) {
            received.add(List.of(words));
        }

        @RootCommand("numbers")
        public void numbers(TestCommandSource source, @Named("numbers") List<Integer> numbers) {
            received.add(numbers);
        }

        @RootCommand("pairs")
        public void pairs(TestCommandSource source, @Named("pairs") Map<String, String> pairs) {
            received.add(pairs);
        }

        @RootCommand("shouting")
        public void shouting(TestCommandSource source, @Named("text") Shouting text) {
            received.add(text);
        }

        @RootCommand("rest")
        public void rest(TestCommandSource source, @Named("rest") Rest rest) {
            received.add(rest);
        }
    }

    public final class Quotes {

        @RootCommand("quote")
        public void quote(TestCommandSource source, @Named("quote") Quote quote) {
            received.add(quote);
        }
    }

    public final class Moods {

        @RootCommand("mood")
        public void mood(TestCommandSource source, @Named("mood") @Greedy @Values("very  happy") String mood) {
            received.add(mood);
        }
    }
}
