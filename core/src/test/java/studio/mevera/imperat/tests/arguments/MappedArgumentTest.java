package studio.mevera.imperat.tests.arguments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Range;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Values;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.Description;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.DefaultValueProvider;
import studio.mevera.imperat.command.arguments.Either;
import studio.mevera.imperat.command.arguments.type.ArgumentMapper;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.ArgumentTypes;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.command.arguments.type.GreedyArgumentType;
import studio.mevera.imperat.command.arguments.type.MappedArgument;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.ExecutionResult;
import studio.mevera.imperat.context.NamedArgumentInput;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.exception.ArgumentParseException;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.permissions.PermissionsData;
import studio.mevera.imperat.providers.SuggestionProvider;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;
import studio.mevera.imperat.tests.parameters.CustomEnum;
import studio.mevera.imperat.tests.parameters.TriCoord;
import studio.mevera.imperat.tests.parameters.TriCoordArgumentType;
import studio.mevera.imperat.util.TypeWrap;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Stream;

/** A type derived with {@code map} reads its input like the original type and only changes the value. */
@DisplayName("Mapped argument types")
class MappedArgumentTest {

    record Arena(String name) {

    }

    record Level(int number) {

    }

    /** What every original type is mapped to where the two are compared. */
    record Mapped(Object value) {

    }

    private static final Map<String, Arena> ARENAS = new TreeMap<>(Map.of(
            "lobby", new Arena("lobby"),
            "desert", new Arena("desert"),
            "old town", new Arena("old town")));

    private final List<Object> received = new ArrayList<>();
    private final ByteArrayOutputStream messages = new ByteArrayOutputStream();

    private static ArgumentType<TestCommandSource, String> string() {
        return ArgumentTypes.string();
    }

    private static ArgumentType<TestCommandSource, Integer> integer() {
        return ArgumentTypes.numeric(Integer.class);
    }

    private static MappedArgument<TestCommandSource, String, Arena> arena() {
        return string().map(Arena.class, ARENAS::get);
    }

    // ---------------------------------------------------------------- the mapper

    @Test
    void mapsTheParsedValue() {
        var imperat = imperat(Arena.class, arena());

        run(imperat, "arena join lobby");

        assertThat(received).containsExactly(ARENAS.get("lobby"));
    }

    @Test
    void theMapperGetsTheContext() {
        var imperat = imperat(Arena.class, string().map(Arena.class, (context, name) -> new Arena(context.source().name() + "/" + name)));

        run(imperat, "arena join lobby");

        assertThat(received).containsExactly(new Arena("CONSOLE/lobby"));
    }

    @Test
    void nullIsAnUnknownValue() {
        var result = execute(imperat(Arena.class, arena()), "arena join moon");

        assertThat(result.getError()).isInstanceOf(ArgumentParseException.class)
                .extracting(error -> ((ResponseException) error).getResponseKey()).isSameAs(ResponseKey.UNKNOWN_VALUE);
        assertThat(messages.toString()).contains("Unknown Arena 'moon'");
        assertThat(received).isEmpty();
    }

    @Test
    void theUnknownInputIsTheWholeTextOfTheValue() {
        var imperat = imperat(Arena.class, new TriCoordArgumentType().map(Arena.class, coordinates -> null));

        execute(imperat, "arena join 1 2 3");

        assertThat(messages.toString()).contains("Unknown Arena '1 2 3'");
    }

    @Test
    void theMessageForAnUnknownValueCanBeReplaced() {
        var imperat = imperat(Arena.class, arena());
        imperat.config().getResponseRegistry()
                .registerResponse(ResponseKey.UNKNOWN_VALUE, () -> "No %value_type% named %input%", "input", "value_type");

        execute(imperat, "arena join moon");

        assertThat(messages.toString()).contains("No Arena named moon");
    }

    @Test
    void theMapperCanRefuseAValueWithItsOwnError() {
        var imperat = imperat(Arena.class, string().map(Arena.class, (context, name) -> {
            throw new CommandException(name + " is closed");
        }));

        var result = execute(imperat, "arena join lobby");

        assertThat(result.getError()).isExactlyInstanceOf(CommandException.class).hasMessage("lobby is closed");
    }

    @Test
    void anErrorOfTheOriginalTypeIsUnchanged() {
        var imperat = imperat(Level.class, integer().map(Level.class, Level::new));

        execute(imperat, "level set high");

        assertThat(messages.toString()).contains("Invalid integer format 'high'");
    }

    @Test
    void nullOfTheOriginalTypeIsNotMapped() throws CommandException {
        ArgumentType<TestCommandSource, String> nothing = new SimpleArgumentType<>(String.class) {
            @Override
            public String parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                    @NotNull String input) {
                return null;
            }
        };
        var mapped = nothing.map(Integer.class, String::length);

        assertThat(mapped.parse(null, null, Cursor.of(context(), List.of("x")))).isNull();
    }

    @Test
    void mapsAgain() {
        var imperat = imperat(Level.class, arena().map(String.class, Arena::name).map(Level.class, name -> new Level(name.length())));

        run(imperat, "level set desert");
        execute(imperat, "level set moon");

        assertThat(received).containsExactly(new Level(6));
        assertThat(messages.toString()).contains("Unknown Arena 'moon'");
    }

    @Test
    void tellsWhatItWasDerivedFrom() {
        var original = string();
        var arena = original.map(Arena.class, ARENAS::get);
        var level = arena.map(Level.class, found -> new Level(1)).withSuggestions((context, argument) -> List.of("lobby"));

        assertThat(level.getOriginalType()).isSameAs(arena);
        assertThat(level.unmapped()).isSameAs(original);
    }

    @Test
    void mapsToAGenericType() {
        var type = new TypeWrap<List<Arena>>() {
        };
        var all = string().map(type, name -> name.equals("all") ? List.copyOf(ARENAS.values()) : null);
        var withContext = string().map(type, (context, name) -> List.of(new Arena(name)));

        assertThat(all.type()).isEqualTo(type.getType()).isEqualTo(withContext.type());
        assertThat(outcome(all, false, "all")).isEqualTo(List.copyOf(ARENAS.values()));
        assertThat(outcome(all, false, "none")).asString().contains("ArgumentParseException");
        assertThat(outcome(withContext, false, "new")).isEqualTo(List.of(new Arena("new")));
    }

    @Test
    void aPrimitiveClassStandsForItsWrapper() {
        assertThat(string().map(int.class, String::length).type()).isEqualTo(Integer.class);
    }

    // ---------------------------------------------------------------- the input

    /** Each line gives the same result for the original type and for the mapped one, whether it is typed or arrives by name. */
    @TestFactory
    Stream<DynamicTest> readsItsInputLikeTheOriginal() {
        return Stream.of(
                like("string", string(), false, "a", "a b", "\"a b\"", "a b c"),
                like("greedy string", string(), true, "a", "a b", "\"a b\" c", "a -b c"),
                like("integer", integer(), false, "5", "x", "5 6", "5 six"),
                like("enum", new CustomEnumArgument(), false, "VALUE_1", "nothing", "VALUE_1 x"),
                like("three tokens", new TriCoordArgumentType(), false, "1", "1 2", "1 2 3", "1 2 3 4", "a b c", "\"1 2 3\""),
                like("rest of the line", new Shout(), false, "a", "a b", "a \"b c\""),
                like("list", strings(), false, "a", "a b", "\"a b\" c"),
                like("one or three tokens", oneOrThree(), false, "1", "1 2", "1 2 3", "1 2 3 4", "x"),
                like("optional", ArgumentTypes.optional(new TypeWrap<>() {
                }, integer()), false, "1", "1 2", "x"),
                like("optional greedy string", ArgumentTypes.optional(new TypeWrap<>() {
                }, string()), true, "a", "a b")
        ).flatMap(tests -> tests);
    }

    private Stream<DynamicTest> like(String name, ArgumentType<TestCommandSource, ?> original, boolean greedy, String... lines) {
        ArgumentType<TestCommandSource, Mapped> mapped = original.map(Mapped.class, Mapped::new);
        ArgumentType<TestCommandSource, Mapped> twice = original.map(Mapped.class, Mapped::new).map(Mapped.class, value -> value);
        return Stream.of(lines).flatMap(line -> Stream.of(mapped, twice).map(type -> dynamicTest(name + ": " + line, () -> {
            assertThat(describe(outcome(type, greedy, line))).isEqualTo(describe(outcome(original, greedy, line)));
            assertThat(describe(namedOutcome(type, greedy, line))).isEqualTo(describe(namedOutcome(original, greedy, line)));
            assertThat(describe(outcomeBeforeText(type, line))).isEqualTo(describe(outcomeBeforeText(original, line)));
        })));
    }

    private static String describe(Object outcome) {
        if (outcome instanceof Mapped mapped) {
            return describe(mapped.value());
        }
        if (outcome instanceof Either<?, ?> either) {
            return describe(either.getPrimary().isPresent() ? either.getPrimary() : either.getFallback());
        }
        return outcome instanceof List<?> values ? values.stream().map(MappedArgumentTest::describe).toList().toString() : String.valueOf(outcome);
    }

    /** The value, or the error, of a command whose only argument has {@code type}. */
    private Object outcome(ArgumentType<TestCommandSource, ?> type, boolean greedy, String line) {
        var imperat = imperat(Arena.class, arena());
        imperat.registerSimpleCommand(command(imperat, argument("value", type, greedy)));
        return outcome(imperat.execute(source(), "cmd " + line), "value");
    }

    private Object namedOutcome(ArgumentType<TestCommandSource, ?> type, boolean greedy, String line) {
        var imperat = imperat(Arena.class, arena());
        imperat.registerSimpleCommand(command(imperat, argument("value", type, greedy)));
        var input = NamedArgumentInput.of(List.of(), Map.of("value", line), List.of(line));
        var context = imperat.config().getContextFactory().createContext(imperat, source(), imperat.getCommand("cmd"), "cmd", input);
        return outcome(imperat.execute(context), "value");
    }

    /** Like {@link #outcome}, with an optional argument that takes what {@code type} leaves behind. */
    private Object outcomeBeforeText(ArgumentType<TestCommandSource, ?> type, String line) {
        var imperat = imperat(Arena.class, arena());
        if (isGreedy(type)) {
            return "must come last";
        }
        imperat.registerSimpleCommand(command(imperat, argument("value", type, false), Argument.<TestCommandSource>optionalGreedy("text").build()));
        var result = imperat.execute(source(), "cmd " + line);
        Object value = outcome(result, "value");
        return result.hasFailed() ? value : Arrays.asList(value, outcome(result, "text"));
    }

    private static boolean isGreedy(ArgumentType<TestCommandSource, ?> type) {
        return type.isGreedy(argument("value", type, false));
    }

    private static Object outcome(ExecutionResult<TestCommandSource> result, String argument) {
        if (result.hasFailed()) {
            var error = Objects.requireNonNull(result.getError());
            return error.getClass().getSimpleName() + ": " + error.getMessage();
        }
        return Objects.requireNonNull(result.getExecutionContext()).getArgument(argument);
    }

    @SafeVarargs
    private static Command<TestCommandSource> command(TestImperat imperat, Argument<TestCommandSource>... arguments) {
        return Command.create(imperat, "cmd")
                       .pathway(CommandPathway.<TestCommandSource>builder().arguments(arguments).execute((source, context) -> {
                       }))
                       .build();
    }

    private static <T> Argument<TestCommandSource> argument(String name, ArgumentType<TestCommandSource, T> type, boolean greedy) {
        return Argument.of(name, type, PermissionsData.empty(), Description.EMPTY, false, greedy, DefaultValueProvider.empty(), null, List.of());
    }

    @Test
    void delegatesWhatPlatformsAskFor() {
        var imperat = imperat(Arena.class, arena());
        for (var original : List.of(string(), integer(), new TriCoordArgumentType(), new Shout(), strings(), oneOrThree())) {
            var mapped = original.map(Mapped.class, Mapped::new);
            var argument = argument("value", mapped, false);
            var originalArgument = argument("value", original, false);

            assertThat(mapped.getTokenCounts(argument, imperat.config())).isEqualTo(original.getTokenCounts(originalArgument, imperat.config()));
            assertThat(mapped.getNumberOfParametersToConsume(argument)).isEqualTo(original.getNumberOfParametersToConsume(originalArgument));
            assertThat(mapped.isGreedy(argument)).isEqualTo(original.isGreedy(originalArgument));
            assertThat(argument.isGreedy()).isEqualTo(originalArgument.isGreedy());
            assertThat(argument.format()).isEqualTo(originalArgument.format());
            assertThat(mapped.tokenizeValue(argument, " a  b ")).isEqualTo(original.tokenizeValue(originalArgument, " a  b "));
            assertThat(mapped.readsTextAsTyped(argument("value", mapped, true)))
                    .isEqualTo(original.readsTextAsTyped(argument("value", original, true)));
            assertThat(mapped.getPriority()).isEqualTo(original.getPriority());
            assertThat(mapped.unmapped()).isSameAs(original);
            assertThat(mapped.map(Object.class, value -> value).unmapped()).isSameAs(original);
            assertThat(original.unmapped()).isSameAs(original);
            assertThat(mapped.type()).isEqualTo(Mapped.class);
        }
    }

    @Test
    void readsTheWholeTextOfAGreedyArgument() {
        var imperat = imperat(Arena.class, arena());

        run(imperat, "arena rename old town");
        run(imperat, "arena maybe old town");
        run(imperat, "arena later old town");
        run(imperat, "arena maybelater old town");

        var town = ARENAS.get("old town");
        assertThat(received).containsExactly(town, Optional.of(town), town, "old");
    }

    @Test
    void theMapperOfAGreedyArgumentGetsTheTextAsTyped() {
        var imperat = imperat(Arena.class, string().map(Arena.class, Arena::new));

        for (String command : List.of("rename", "maybe", "later")) {
            var result = execute(imperat, "arena " + command + "  old  \"big  town\" ");

            assertThat(Objects.requireNonNull(result.getExecutionContext().getParsedArgument("arena")).getArgumentRawInput())
                    .isEqualTo("old  \"big  town\"");
        }

        var typed = new Arena("old  \"big  town\"");
        assertThat(received).containsExactly(typed, Optional.of(typed), typed);
    }

    @Test
    void anUnknownGreedyValueIsShownAsTyped() {
        execute(imperat(Arena.class, arena()), "arena rename old  \"big  town\"");

        assertThat(messages.toString()).contains("Unknown Arena 'old  \"big  town\"'");
    }

    @Test
    void aLimitedGreedyArgumentLeavesTheLastWordToAMappedOne() {
        var imperat = imperat(Arena.class, arena());

        run(imperat, "arena announce the lobby is open lobby");

        assertThat(received).containsExactly("the lobby is open", ARENAS.get("lobby"));
    }

    // ---------------------------------------------------------------- registered for its class

    @Test
    void worksInsideOtherTypes() {
        var imperat = imperat(Arena.class, arena());

        run(imperat, "arena wrapped lobby desert lobby");
        run(imperat, "arena wrapped lobby 5 lobby");
        run(imperat, "arena list lobby desert");
        run(imperat, "arena array desert lobby");
        run(imperat, "arena pairs lobby,1 desert,2");

        var lobby = ARENAS.get("lobby");
        var desert = ARENAS.get("desert");
        assertThat(received).containsExactly(
                Optional.of(lobby), desert, lobby,
                Optional.of(lobby), 5, lobby,
                List.of(lobby, desert),
                List.of(desert, lobby),
                Map.of(lobby, 1, desert, 2));
    }

    @Test
    void anUnknownValueFailsInsideOtherTypes() {
        var imperat = imperat(Arena.class, arena());

        for (String line : List.of("arena list lobby moon", "arena pairs moon,1", "arena maybe moon", "arena flagged -to moon")) {
            messages.reset();
            execute(imperat, line);
            assertThat(messages.toString()).as(line).contains("Unknown Arena 'moon'");
        }
        assertThat(received).isEmpty();
    }

    @Test
    void anUnknownValueFailsItsFuture() {
        var imperat = imperat(Arena.class, arena());

        execute(imperat, "arena later moon");

        assertThat(received).singleElement().isInstanceOf(ArgumentParseException.class);
    }

    @Test
    void isTheValueOfAFlag() {
        var imperat = imperat(Arena.class, arena());

        run(imperat, "arena flagged -to desert");
        run(imperat, "arena flagged -to=lobby");
        run(imperat, "arena flagged");

        assertThat(received).containsExactly(ARENAS.get("desert"), ARENAS.get("lobby"), null);
    }

    @Test
    void aFlagTakesAllTokensOfTheOriginalType() {
        var imperat = imperat(Arena.class, new TriCoordArgumentType().map(Arena.class, at -> new Arena("arena at " + (int) at.x)));

        run(imperat, "arena flagged -to 7 8 9");

        assertThat(received).containsExactly(new Arena("arena at 7"));
    }

    @Test
    void usesDefaultValues() {
        run(imperat(Arena.class, arena()), "arena home");
        // The original type brings a default of its own.
        run(imperat(Arena.class, ArgumentTypes.<TestCommandSource>bool().map(Arena.class, open -> new Arena("open=" + open))), "arena visit");
        run(imperat(Arena.class, arena()), "arena visit");

        assertThat(received).containsExactly(ARENAS.get("lobby"), new Arena("open=false"), null);
    }

    // ---------------------------------------------------------------- @Range and @Values

    @Test
    void aRangeChecksTheResultingNumber() {
        var numbers = Map.of("one", 1, "nine", 9);
        var imperat = imperat(Integer.class, string().map(Integer.class, numbers::get));
        imperat.registerCommand(new Numbers());

        run(imperat, "number one");
        execute(imperat, "number nine");
        run(imperat, "number maybe one");

        assertThat(received).containsExactly(1, Optional.of(1));
        assertThat(messages.toString()).contains("Value '9'");
        // The bounds are no text that this type can read.
        assertThat(complete(imperat, "number ")).isEqualTo(List.of("maybe"));
    }

    @Test
    void aRangeOnTheOriginalNumberIsNotSuggestedForAnother() {
        var imperat = imperat(Integer.class, integer().map(Integer.class, number -> number * 2));
        imperat.registerCommand(new Numbers());

        run(imperat, "number 2");
        execute(imperat, "number 4");

        assertThat(received).containsExactly(4);
        assertThat(messages.toString()).contains("Value '8'");
        assertThat(complete(imperat, "number ")).isEqualTo(List.of("maybe"));
    }

    @Test
    void aRangeOnSomethingElseThanANumberIsIgnored() {
        var imperat = imperat(Level.class, integer().map(Level.class, Level::new));

        run(imperat, "level ranged 50");

        assertThat(received).containsExactly(new Level(50));
    }

    @Test
    void allowedValuesAreTheTextOfTheInput() {
        var imperat = imperat(Level.class, integer().map(Level.class, Level::new));

        run(imperat, "level listed 2");
        execute(imperat, "level listed 3");

        assertThat(received).containsExactly(new Level(2));
        assertThat(complete(imperat, "level listed ")).containsExactly("1", "2");
    }

    // ---------------------------------------------------------------- suggestions

    @Test
    void suggestsWhatTheOriginalTypeDoes() {
        var provider = new RecordingProvider("a", "b");
        var original = new Suggesting(provider);

        assertThat(original.map(Arena.class, Arena::new).getSuggestionProvider()).isSameAs(provider);
        assertThat(string().map(Arena.class, Arena::new).getSuggestionProvider()).isNull();
        assertThat(complete(imperat(Arena.class, original.map(Arena.class, Arena::new)), "arena join ")).containsExactly("a", "b");
        assertThat(complete(imperat(Arena.class, original.map(Arena.class, Arena::new)), "arena flagged -to ")).containsExactly("a", "b");
        assertThat(complete(imperat(Arena.class, original.map(Arena.class, Arena::new)), "arena maybe ")).containsExactly("a", "b");
    }

    /** It tells for the value of a flag whether to try several numbers of tokens. */
    @Test
    void aMappedTypeSpansAsManyTokensAsTheOriginal() {
        var imperat = TestImperatConfig.builder().build();
        Argument<TestCommandSource> argument = Argument.<TestCommandSource>requiredText("value").build();
        for (ArgumentType<TestCommandSource, ?> original : List.of(new Suggesting(new RecordingProvider("a")), ArgumentTypes.<TestCommandSource>string())) {
            assertThat(original.map(Arena.class, value -> new Arena("a")).hasVariableTokenCount(argument, imperat.config()))
                    .isEqualTo(original.hasVariableTokenCount(argument, imperat.config()));
        }
    }

    @Test
    void replacedSuggestionsAlsoReplaceTheStaticOnes() {
        var mapped = new Suggesting(new RecordingProvider("a")).map(Arena.class, Arena::new);
        mapped.addStaticSuggestions("b");
        var replaced = mapped.withSuggestions((context, argument) -> List.of("c"));
        replaced.addStaticSuggestions("d");

        assertThat(complete(imperat(Arena.class, mapped), "arena join ")).containsExactly("a", "b");
        assertThat(complete(imperat(Arena.class, replaced), "arena join ")).containsExactly("c", "d");
    }

    @Test
    void aMissingMapperOrProviderFailsAtOnce() {
        var original = new Suggesting(new RecordingProvider("a"));

        assertThatNullPointerException().isThrownBy(() -> original.map(Arena.class, (ArgumentMapper<TestCommandSource, String, Arena>) null));
        assertThatNullPointerException().isThrownBy(() -> original.map(Arena.class, (Function<String, Arena>) null));
        assertThatNullPointerException().isThrownBy(() -> original.map(Arena.class, Arena::new).withSuggestions(null));
    }

    @Test
    void suggestionsCanBeReplaced() {
        var original = new Suggesting(new RecordingProvider("a"));
        var mapped = original.map(Arena.class, Arena::new);
        var names = mapped.withSuggestions((context, argument) -> List.copyOf(ARENAS.keySet()));

        assertThat(complete(imperat(Arena.class, names), "arena join ")).containsExactlyElementsOf(ARENAS.keySet());
        assertThat(complete(imperat(Arena.class, names), "arena join d")).containsExactly("desert");
        assertThat(complete(imperat(Arena.class, names.map(Arena.class, value -> value)), "arena join ")).containsExactlyElementsOf(ARENAS.keySet());
        assertThat(complete(imperat(Arena.class, mapped), "arena join ")).containsExactly("a");
        assertThat(complete(imperat(Arena.class, names), "arena suggested ")).containsExactly("mine");
        assertThat(names.type()).isEqualTo(Arena.class);

        assertThat(mapped.hasOwnSuggestions()).isFalse();
        assertThat(names.hasOwnSuggestions()).isTrue();
        assertThat(names.map(String.class, Arena::name).hasOwnSuggestions()).isTrue();
    }

    @Test
    void addedSuggestionsStayWithTheMappedType() {
        var provider = new RecordingProvider("a");
        var original = new Suggesting(provider);
        var mapped = original.map(Arena.class, Arena::new);
        mapped.addStaticSuggestions("b", "c");
        var plain = string().map(Arena.class, Arena::new);
        plain.addStaticSuggestions("d");

        assertThat(complete(imperat(Arena.class, mapped), "arena join ")).containsExactly("a", "b", "c");
        assertThat(original.getSuggestionProvider()).isSameAs(provider);
        assertThat(complete(imperat(Arena.class, plain), "arena join ")).containsExactly("d");
        assertThat(mapped.hasOwnSuggestions()).isTrue();

        provider.calls.clear();
        assertThat(mapped.getSuggestionProvider().provideAsynchronously(null, null).join()).containsExactly("a", "b", "c");
        assertThat(provider.calls).containsExactly("async");
    }

    // ---------------------------------------------------------------- setup

    private TestImperat imperat(Class<?> type, ArgumentType<TestCommandSource, ?> argumentType) {
        var imperat = TestImperatConfig.builder().argType(TriCoord.class, new TriCoordArgumentType()).build();
        imperat.config().registerArgType(type, argumentType);
        if (type == Arena.class) {
            imperat.registerCommand(new Arenas());
        } else if (type == Level.class) {
            imperat.registerCommand(new Levels());
        }
        return imperat;
    }

    private TestCommandSource source() {
        return new TestCommandSource(new PrintStream(messages, true));
    }

    private ExecutionResult<TestCommandSource> execute(TestImperat imperat, String line) {
        return imperat.execute(source(), line);
    }

    private void run(TestImperat imperat, String line) {
        assertThat(execute(imperat, line).getError()).as(line).isNull();
    }

    private List<String> complete(TestImperat imperat, String line) {
        return imperat.autoComplete(source(), line).join();
    }

    private CommandContext<TestCommandSource> context() {
        var imperat = imperat(Arena.class, arena());
        return imperat.config().getContextFactory().createContext(imperat, source(), imperat.getCommand("arena"), "arena",
                ArgumentInput.parse("x"));
    }

    private static ArgumentType<TestCommandSource, List<String>> strings() {
        return ArgumentTypes.collection(new TypeWrap<>() {
        }, ArrayList::new, string());
    }

    /** Reads one token or three, which the configuration of the command has to know about. */
    private static ArgumentType<TestCommandSource, Either<Integer, TriCoord>> oneOrThree() {
        return ArgumentTypes.either(new TypeWrap<>() {
        }, TypeWrap.of(Integer.class), TypeWrap.of(TriCoord.class));
    }

    private static final class CustomEnumArgument extends SimpleArgumentType<TestCommandSource, CustomEnum> {

        @Override
        public CustomEnum parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull String input) {
            return CustomEnum.valueOf(input);
        }
    }

    private static final class Shout extends GreedyArgumentType<TestCommandSource, String> {

        @Override
        public String parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull String joinedInput) {
            return joinedInput.toUpperCase();
        }
    }

    private static final class Suggesting extends SimpleArgumentType<TestCommandSource, String> {

        private final SuggestionProvider<TestCommandSource> provider;

        Suggesting(SuggestionProvider<TestCommandSource> provider) {
            this.provider = provider;
        }

        @Override
        public String parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull String input) {
            return input;
        }

        @Override
        public SuggestionProvider<TestCommandSource> getSuggestionProvider() {
            return provider;
        }
    }

    private static final class RecordingProvider implements SuggestionProvider<TestCommandSource> {

        private final List<String> calls = new ArrayList<>();
        private final List<String> suggestions;

        RecordingProvider(String... suggestions) {
            this.suggestions = List.of(suggestions);
        }

        @Override
        public List<String> provide(SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument) {
            calls.add("sync");
            return suggestions;
        }

        @Override
        public CompletableFuture<List<String>> provideAsynchronously(SuggestionContext<TestCommandSource> context,
                Argument<TestCommandSource> argument) {
            calls.add("async");
            return CompletableFuture.completedFuture(suggestions);
        }
    }

    @RootCommand("arena")
    public final class Arenas {

        @SubCommand("join")
        public void join(TestCommandSource source, @Named("arena") Arena arena) {
            received.add(arena);
        }

        @SubCommand("suggested")
        public void suggested(TestCommandSource source, @Named("arena") @Suggest("mine") Arena arena) {
            received.add(arena);
        }

        @SubCommand("rename")
        public void rename(TestCommandSource source, @Named("arena") @Greedy Arena arena) {
            received.add(arena);
        }

        @SubCommand("maybe")
        public void maybe(TestCommandSource source, @Named("arena") @Greedy Optional<Arena> arena) {
            received.add(arena);
        }

        @SubCommand("later")
        public void later(TestCommandSource source, @Named("arena") @Greedy CompletableFuture<Arena> arena) {
            received.add(valueOf(arena));
        }

        /** {@code @Greedy} does not reach through two wrappers for a plain String either. */
        @SubCommand("maybelater")
        public void maybeLater(TestCommandSource source, @Named("name") @Greedy CompletableFuture<Optional<String>> name) {
            received.add(((Optional<?>) valueOf(name)).orElseThrow());
        }

        @SubCommand("announce")
        public void announce(TestCommandSource source, @Named("text") @Greedy(limit = 10) String text, @Named("arena") Arena arena) {
            received.add(text);
            received.add(arena);
        }

        @SubCommand("wrapped")
        public void wrapped(
                TestCommandSource source,
                @Named("first") Optional<Arena> first,
                @Named("second") Either<Arena, Integer> second,
                @Named("third") CompletableFuture<Arena> third
        ) {
            received.add(first);
            received.add(second.getPrimary().<Object>map(arena -> arena).orElseGet(() -> second.getFallback().orElseThrow()));
            received.add(valueOf(third));
        }

        @SubCommand("list")
        public void list(TestCommandSource source, @Named("arenas") List<Arena> arenas) {
            received.add(arenas);
        }

        @SubCommand("array")
        public void array(TestCommandSource source, @Named("arenas") Arena[] arenas) {
            received.add(List.of(arenas));
        }

        @SubCommand("pairs")
        public void pairs(TestCommandSource source, @Named("arenas") Map<Arena, Integer> arenas) {
            received.add(arenas);
        }

        @SubCommand("flagged")
        public void flagged(TestCommandSource source, @Flag("to") Arena to) {
            received.add(to);
        }

        @SubCommand("home")
        public void home(TestCommandSource source, @Named("arena") @Default("lobby") Arena arena) {
            received.add(arena);
        }

        @SubCommand("visit")
        public void visit(TestCommandSource source, @Named("arena") @studio.mevera.imperat.annotations.types.Optional Arena arena) {
            received.add(arena);
        }

        private static Object valueOf(CompletableFuture<?> future) {
            var failure = catchThrowable(future::join);
            return failure == null ? future.join() : failure.getCause();
        }
    }

    @RootCommand("level")
    public final class Levels {

        @SubCommand("set")
        public void set(TestCommandSource source, @Named("level") Level level) {
            received.add(level);
        }

        @SubCommand("ranged")
        public void ranged(TestCommandSource source, @Named("level") @Range(min = 1, max = 5) Level level) {
            received.add(level);
        }

        @SubCommand("listed")
        public void listed(TestCommandSource source, @Named("level") @Values({"1", "2"}) Level level) {
            received.add(level);
        }
    }

    @RootCommand("number")
    public final class Numbers {

        @Execute
        public void run(TestCommandSource source, @Named("number") @Range(min = 1, max = 5) Integer number) {
            received.add(number);
        }

        @SubCommand("maybe")
        public void maybe(TestCommandSource source, @Named("number") @Range(min = 1, max = 5) Optional<Integer> number) {
            received.add(number);
        }
    }
}
