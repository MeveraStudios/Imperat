package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.interactions.commands.Command.Choice;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.requests.restaction.CommandListUpdateAction;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import studio.mevera.imperat.annotations.parameters.NumericArgumentDecorator;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.Range;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.annotations.types.Values;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.FlagArgumentBuilder;
import studio.mevera.imperat.command.arguments.NumericRange;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.ArgumentTypes;
import studio.mevera.imperat.command.arguments.type.EnumArgument;
import studio.mevera.imperat.command.arguments.type.NumberArgument;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.command.arguments.validator.ConstrainedValueValidator;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.util.TypeWrap;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@DisplayName("Choices and limits of slash command options")
final class SlashOptionLimitsTest {

    private final SlashInvoker invoker = new SlashInvoker();
    private final List<Object> calls = new ArrayList<>();

    enum Color {
        RED, GREEN, BLUE
    }

    enum Letter {
        A, B, C, D, E, F, G, H, I, J, K, L, M, N, O, P, Q, R, S, T, U, V, W, X, Y
    }

    enum TooMany {
        A, B, C, D, E, F, G, H, I, J, K, L, M, N, O, P, Q, R, S, T, U, V, W, X, Y, Z
    }

    /** Reads a color in any case. */
    private static final class LenientColor extends SimpleArgumentType<JdaCommandSource, Color> {

        @Override
        public Color parse(
                @NotNull CommandContext<JdaCommandSource> context,
                @NotNull Argument<JdaCommandSource> argument,
                @NotNull String input
        ) {
            return Color.valueOf(input.toUpperCase());
        }
    }

    // ---------------------------------------------------------------- choices

    @RootCommand("paint")
    public final class Paint {

        @Execute
        public void paint(
                JdaCommandSource source,
                @Named("color") Color color,
                @Named("edge") Color edge,
                @Named("fill") java.util.Optional<Color> fill,
                @Named("later") CompletableFuture<Color> later,
                @Flag("shade") Color shade,
                @Switch("gloss") boolean gloss,
                @Named("note") @Optional String note
        ) {
            calls.add(Arrays.asList(color, edge, fill, later.join(), shade, gloss, note));
        }
    }

    @Test
    void anEnumOffersItsConstants() {
        var options = options(new Paint());

        for (String name : List.of("color", "edge", "fill", "later", "shade")) {
            assertThat(options.get(name).getType()).as(name).isEqualTo(OptionType.STRING);
            assertThat(options.get(name).getChoices()).as(name)
                    .extracting(Choice::getName, Choice::getAsString)
                    .containsExactly(tuple("RED", "RED"), tuple("GREEN", "GREEN"), tuple("BLUE", "BLUE"));
        }
        assertThat(options.get("gloss").getType()).isEqualTo(OptionType.BOOLEAN);
        assertThat(options.get("gloss").getChoices()).isEmpty();
        assertThat(options.get("note").getChoices()).isEmpty();
    }

    @Test
    void aChosenConstantReachesTheHandler() {
        invoker.register("paint", new Paint());

        invoker.invoke("paint", Map.of(
                "color", SlashInvoker.text("RED"),
                "edge", SlashInvoker.text("GREEN"),
                "fill", SlashInvoker.text("BLUE"),
                "later", SlashInvoker.text("RED"),
                "shade", SlashInvoker.text("GREEN"),
                "gloss", SlashInvoker.bool(true)
        ));

        assertThat(calls).containsExactly(Arrays.asList(
                Color.RED, Color.GREEN, java.util.Optional.of(Color.BLUE), Color.RED, Color.GREEN, true, null));
    }

    @Test
    void moreThan25ConstantsAreNotOffered() {
        assertThat(choicesOf(enumType(Letter.class))).hasSize(25);
        assertThat(choicesOf(enumType(TooMany.class))).isEmpty();
    }

    @Test
    void aMappedEnumOffersTheConstantsItReads() {
        assertThat(choicesOf(enumType(Color.class).map(Integer.class, Enum::ordinal))).containsExactly("RED", "GREEN", "BLUE");
    }

    @Test
    void anEnumWithATypeOfItsOwnOffersNothing() {
        // Nobody knows what that type reads.
        assertThat(choicesOf(new LenientColor())).isEmpty();
    }

    @RootCommand("values")
    public final class ValuesCommand {

        @Execute
        public void run(
                JdaCommandSource source,
                @Named("text") @Values({"Yes|No", "two words"}) String text,
                @Named("count") @Values({"1", "16", "064"}) int count,
                @Named("speed") @Values({"0.5", "1", "2.0"}) double speed,
                @Named("any-case") @Values(value = {"Easy", "Hard"}, caseSensitive = false) String anyCase,
                @Named("warm") @Values({"RED", "PINK"}) Color warm,
                @Named("cold") @Values(value = {"green", "blue"}, caseSensitive = false) Color cold,
                @Named("sure") @Values("true") Boolean sure,
                @Flag("mode") @Values({"fast", "slow"}) String mode,
                @Flag("level") @Values({"1.0", "2"}) Double level
        ) {
            calls.add(Arrays.asList(text, count, speed, anyCase, warm, cold, sure, mode, level));
        }
    }

    @Test
    void declaredValuesAreOffered() {
        var options = options(new ValuesCommand());

        assertThat(names(options.get("text"))).containsExactly("Yes", "No", "two words");
        assertThat(options.get("count").getType()).isEqualTo(OptionType.INTEGER);
        assertThat(options.get("count").getChoices()).extracting(Choice::getName, Choice::getAsLong)
                .containsExactly(tuple("1", 1L), tuple("16", 16L), tuple("064", 64L));
        assertThat(options.get("speed").getType()).isEqualTo(OptionType.NUMBER);
        assertThat(options.get("speed").getChoices()).extracting(Choice::getName, Choice::getAsDouble)
                .containsExactly(tuple("0.5", 0.5), tuple("1", 1.0), tuple("2.0", 2.0));
        assertThat(names(options.get("any-case"))).containsExactly("Easy", "Hard");
        assertThat(names(options.get("mode"))).containsExactly("fast", "slow");
        assertThat(names(options.get("level"))).containsExactly("1.0", "2");
    }

    @Test
    void anEnumOnlyOffersTheConstantsThatItsValuesAllow() {
        var options = options(new ValuesCommand());

        assertThat(names(options.get("warm"))).containsExactly("RED");
        assertThat(names(options.get("cold"))).containsExactly("GREEN", "BLUE");
    }

    @Test
    void aBooleanStaysABoolean() {
        var sure = options(new ValuesCommand()).get("sure");

        assertThat(sure.getType()).isEqualTo(OptionType.BOOLEAN);
        assertThat(sure.getChoices()).isEmpty();
    }

    @Test
    void chosenNumbersArriveTheWayTheyAreDeclared() {
        invoker.register("values", new ValuesCommand());

        // @Values compares text, and Discord sends the choice "1" of a decimal option as 1.0.
        invoker.invoke("values", Map.of(
                "text", SlashInvoker.text("two words"),
                "count", SlashInvoker.integer(64),
                "speed", SlashInvoker.number(1.0),
                "any-case", SlashInvoker.text("Easy"),
                "warm", SlashInvoker.text("RED"),
                "sure", SlashInvoker.bool(true),
                "cold", SlashInvoker.text("BLUE"),
                "mode", SlashInvoker.text("slow"),
                "level", SlashInvoker.number(2.0)
        ));

        assertThat(calls).containsExactly(Arrays.asList("two words", 64, 1.0, "Easy", Color.RED, Color.BLUE, true, "slow", 2.0));
    }

    @Test
    void valuesThatDoNotFitAreNotOffered() {
        assertThat(choicesOf(text(numbered(25)))).hasSize(25);
        assertThat(choicesOf(text(numbered(26)))).isEmpty();
        assertThat(choicesOf(text(List.of("a", "x".repeat(100))))).hasSize(2);
        assertThat(choicesOf(text(List.of("a", "x".repeat(101))))).isEmpty();
        assertThat(choicesOf(text(List.of("a", "")))).isEmpty();
        assertThat(choicesOf(text(List.of("a", " ")))).isEmpty();
        assertThat(choicesOf(text(List.of("a ", "b")))).isEmpty();
        assertThat(choicesOf(text(List.of("a", "A")))).as("names that only differ in case").isEmpty();
    }

    @Test
    void oneNumberWithTwoSpellingsIsNotOffered() {
        var speed = Argument.required("value", ArgumentTypes.<JdaCommandSource, Double>numeric(Double.class))
                            .validate(new ConstrainedValueValidator<>(new LinkedHashSet<>(List.of("1", "1.0")), true));

        assertThat(optionOf(pathway().arguments(speed)).getChoices()).isEmpty();
    }

    @Test
    void valuesOfAnyTypeThatReadsTextAreOffered() {
        var duration = Argument.required("value", ArgumentTypes.<JdaCommandSource>duration())
                               .validate(new ConstrainedValueValidator<>(new LinkedHashSet<>(List.of("1h", "2h")), true));

        assertThat(names(optionOf(pathway().arguments(duration)))).containsExactly("1h", "2h");
    }

    @Test
    void valuesOutsideOfTheRangeAreNotOffered() {
        var type = ArgumentTypes.<JdaCommandSource, Long>numeric(Long.class);

        var option = rangedOption(type, NumericRange.max(10), "1", "5", "100", "100000000000000001");
        assertThat(option.getType()).isEqualTo(OptionType.INTEGER);
        assertThat(names(option)).containsExactly("1", "5");

        assertThat(names(rangedOption(type, NumericRange.of(1, 5), "1", "5"))).containsExactly("1", "5");
        assertThat(names(rangedOption(type, NumericRange.min(1e16), "1", "100000000000000001"))).containsExactly("100000000000000001");
        assertThat(rangedOption(type, NumericRange.max(10), "11", "12").getChoices()).isEmpty();
    }

    // ---------------------------------------------------------------- limits

    @RootCommand("give")
    public final class Give {

        @Execute
        public void give(
                JdaCommandSource source,
                @Named("amount") @Range(min = 1, max = 64) int amount,
                @Named("chance") @Range(min = 0.25, max = 0.75) double chance,
                @Named("at-least") @Range(min = 5) Long atLeast,
                @Named("at-most") @Range(max = 5.5) Float atMost,
                @Named("between") @Range(min = 0.5, max = 9.5) int between,
                @Named("maybe") @Range(min = 1, max = 3) java.util.Optional<Integer> maybe,
                @Named("short") @Range(min = 2) Short small,
                @Named("free") Integer free,
                @Named("open") @Range Integer open,
                @Flag("times") @Range(min = 1, max = 3) Integer times,
                @Named("text") @Optional @Range(min = 1, max = 3) String text
        ) {
        }
    }

    @Test
    void aRangeLimitsTheNumber() {
        var options = options(new Give());

        assertLimits(options.get("amount"), OptionType.INTEGER, 1L, 64L);
        assertLimits(options.get("chance"), OptionType.NUMBER, 0.25, 0.75);
        assertLimits(options.get("at-least"), OptionType.INTEGER, 5L, null);
        assertLimits(options.get("at-most"), OptionType.NUMBER, null, 5.5);
        assertLimits(options.get("between"), OptionType.INTEGER, 1L, 9L);
        assertLimits(options.get("maybe"), OptionType.INTEGER, 1L, 3L);
        assertLimits(options.get("short"), OptionType.INTEGER, 2L, null);
        assertLimits(options.get("free"), OptionType.INTEGER, null, null);
        assertLimits(options.get("open"), OptionType.INTEGER, null, null);
    }

    @Test
    void aRangeThatTheCommandDoesNotCheckIsNotPublished() {
        var options = options(new Give());

        assertLimits(options.get("times"), OptionType.INTEGER, null, null);
        assertLimits(options.get("text"), OptionType.STRING, null, null);
        assertThat(options.get("text").getMinLength()).isNull();
        assertThat(options.get("text").getMaxLength()).isNull();
    }

    @Test
    void aRangeChecksTheMappedValueAndNotTheEnteredOne() {
        ArgumentType<JdaCommandSource, Integer> tens =
                ArgumentTypes.<JdaCommandSource, Integer>numeric(Integer.class).map(Integer.class, entered -> entered * 10);

        assertLimits(rangedOption(tens, NumericRange.of(10, 50)), OptionType.INTEGER, null, null);
        assertLimits(
                rangedOption(ArgumentTypes.optional(new TypeWrap<java.util.Optional<Integer>>() {
                }, tens), NumericRange.of(10, 50)),
                OptionType.INTEGER, null, null);
    }

    @Test
    void limitsBeyondThoseOfDiscordAreLeftOut() {
        var type = ArgumentTypes.<JdaCommandSource, Long>numeric(Long.class);

        assertLimits(rangedOption(type, NumericRange.of(Long.MIN_VALUE, Long.MAX_VALUE)), OptionType.INTEGER, null, null);
        assertLimits(rangedOption(type, NumericRange.of(0, Long.MAX_VALUE)), OptionType.INTEGER, 0L, null);
        assertLimits(
                rangedOption(type, NumericRange.of(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)), OptionType.INTEGER, null, null);
        assertLimits(
                rangedOption(ArgumentTypes.numeric(Double.class), NumericRange.of(-1e300, 1e300)), OptionType.NUMBER, null, null);
    }

    @Test
    void aRangeWithoutAnyNumberIsNotPublished() {
        var type = ArgumentTypes.<JdaCommandSource, Integer>numeric(Integer.class);

        assertLimits(rangedOption(type, NumericRange.of(5, 1)), OptionType.INTEGER, null, null);
        assertLimits(rangedOption(type, NumericRange.of(0.2, 0.8)), OptionType.INTEGER, null, null);
        assertLimits(rangedOption(type, NumericRange.min(Double.NaN)), OptionType.INTEGER, null, null);
    }

    // ---------------------------------------------------------------- numbers that Discord cannot hold

    @RootCommand("whois")
    public final class Whois {

        @Execute
        public void whois(
                JdaCommandSource source,
                @Named("owner") @Values({"100000000000000001", "100000000000000002"}) long owner,
                @Named("id") @Range(min = 1e16) long id
        ) {
            calls.add(List.of(owner, id));
        }
    }

    @Test
    void numbersBeyondTheRangeOfDiscordAreEnteredAsText() {
        var options = options(new Whois());
        assertThat(options.get("owner").getType()).isEqualTo(OptionType.STRING);
        assertThat(names(options.get("owner"))).containsExactly("100000000000000001", "100000000000000002");
        assertLimits(options.get("id"), OptionType.STRING, null, null);

        invoker.register("whois", new Whois());
        invoker.invoke("whois", Map.of(
                "owner", SlashInvoker.text("100000000000000002"), "id", SlashInvoker.text("123456789012345678")));

        assertThat(calls).containsExactly(List.of(100000000000000002L, 123456789012345678L));
    }

    @ParameterizedTest
    @CsvSource({"java.lang.Byte, INTEGER", "java.lang.Short, INTEGER", "java.lang.Integer, INTEGER", "java.lang.Long, INTEGER",
            "java.lang.Float, NUMBER", "java.lang.Double, NUMBER", "java.math.BigInteger, INTEGER", "java.math.BigDecimal, STRING"})
    void everyNumberHasAnOptionThatCanHoldIt(Class<?> number, OptionType expected) {
        ArgumentType<JdaCommandSource, ?> type = invoker.imperat().config().getArgumentType(number);

        assertThat(optionOf(pathway().arguments(Argument.required("value", type))).getType()).isEqualTo(expected);
        assertThat(optionOf(pathway().withFlags(FlagArgumentBuilder.ofFlag("value", type))).getType()).isEqualTo(expected);
    }

    @RootCommand("wrapped")
    public final class Wrapped {

        @Execute
        public void run(
                JdaCommandSource source,
                @Named("number") java.util.Optional<Integer> number,
                @Named("sure") java.util.Optional<Boolean> sure,
                @Named("target") java.util.Optional<User> target,
                @Named("later") CompletableFuture<Double> later
        ) {
            calls.add(List.of(number, sure, target.isPresent(), later.join()));
        }
    }

    @Test
    void aWrappedValueHasTheOptionOfTheValue() {
        assertThat(options(new Wrapped()).values()).extracting(OptionData::getName, OptionData::getType).containsExactlyInAnyOrder(
                tuple("number", OptionType.INTEGER), tuple("sure", OptionType.BOOLEAN),
                tuple("target", OptionType.USER), tuple("later", OptionType.NUMBER));
    }

    @Test
    void aWrappedValueReachesTheHandler() {
        invoker.register("wrapped", new Wrapped());
        var user = Mockito.mock(OptionMapping.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(user.getType()).thenReturn(OptionType.USER);
        Mockito.when(user.getAsUser().getId()).thenReturn("100000000000000001");

        invoker.invoke("wrapped", Map.of(
                "number", SlashInvoker.integer(3), "sure", SlashInvoker.bool(true), "target", user, "later", SlashInvoker.number(0.5)));

        assertThat(calls).containsExactly(List.of(java.util.Optional.of(3), java.util.Optional.of(true), true, 0.5));
    }

    @RootCommand("lookup")
    public final class Lookup {

        @Execute
        public void run(
                JdaCommandSource source,
                @Named("id") java.util.Optional<Long> id,
                @Named("later") CompletableFuture<Long> later,
                @Named("serial") java.util.Optional<BigInteger> serial,
                @Named("at-least") @Range(min = 1) java.util.Optional<Long> atLeast,
                @Named("later-limited") @Range(min = 1, max = 64) CompletableFuture<Long> laterLimited,
                @Named("page") @Range(min = 1, max = 64) java.util.Optional<Long> page,
                @Named("size") @Values({"16", "32"}) java.util.Optional<Long> size,
                @Named("owner") @Values({"1", "100000000000000001"}) java.util.Optional<Long> owner
        ) {
            calls.add(List.of(id, later.join(), serial, page, size, owner));
        }
    }

    @Test
    void aWrappedNumberIsTextUnlessDiscordCanHoldAllItsValues() {
        var options = options(new Lookup());

        for (String name : List.of("id", "later", "serial", "at-least", "later-limited")) {
            assertLimits(options.get(name), OptionType.STRING, null, null);
        }
        assertLimits(options.get("page"), OptionType.INTEGER, 1L, 64L);
        assertThat(options.get("size").getType()).isEqualTo(OptionType.INTEGER);
        assertThat(names(options.get("size"))).containsExactly("16", "32");
        assertThat(options.get("owner").getType()).isEqualTo(OptionType.STRING);
        assertThat(names(options.get("owner"))).containsExactly("1", "100000000000000001");
    }

    @Test
    void aWrappedNumberMayBeAsLongAsADiscordId() {
        invoker.register("lookup", new Lookup());

        invoker.invoke("lookup", Map.of(
                "id", SlashInvoker.text("123456789012345678"),
                "later", SlashInvoker.text("123456789012345679"),
                "serial", SlashInvoker.text("12345678901234567890123"),
                "at-least", SlashInvoker.text("5"),
                "later-limited", SlashInvoker.text("5"),
                "page", SlashInvoker.integer(64),
                "size", SlashInvoker.integer(32),
                "owner", SlashInvoker.text("100000000000000001")));

        assertThat(calls).containsExactly(List.of(
                java.util.Optional.of(123456789012345678L),
                123456789012345679L,
                java.util.Optional.of(new BigInteger("12345678901234567890123")),
                java.util.Optional.of(64L),
                java.util.Optional.of(32L),
                java.util.Optional.of(100000000000000001L)));
    }

    @Test
    void aWrappedFlagMayBeAsLongAsADiscordId() {
        for (Class<?> number : List.of(Long.class, BigInteger.class)) {
            assertThat(optionOf(pathway().withFlags(FlagArgumentBuilder.ofFlag("value", wrapped(numericOf(number))))).getType())
                    .as(number.getSimpleName()).isEqualTo(OptionType.STRING);
        }
        assertThat(optionOf(pathway().withFlags(FlagArgumentBuilder.ofFlag("value", wrapped(ArgumentTypes.numeric(Integer.class))))).getType())
                .isEqualTo(OptionType.INTEGER);
    }

    /** Reads {@code 10k} as 10000. */
    private static final class Thousands extends SimpleArgumentType<JdaCommandSource, Integer> {

        @Override
        public Integer parse(
                @NotNull CommandContext<JdaCommandSource> context,
                @NotNull Argument<JdaCommandSource> argument,
                @NotNull String input
        ) {
            return Integer.parseInt(input.replace("k", "000"));
        }
    }

    /** The same, based on the framework's class for numbers. */
    private static final class ThousandsNumber extends NumberArgument<JdaCommandSource, Integer> {

        @Override
        public Integer parse(
                @NotNull CommandContext<JdaCommandSource> context,
                @NotNull Argument<JdaCommandSource> argument,
                @NotNull String input
        ) {
            return Integer.parseInt(input.replace("k", "000"));
        }

        @Override
        public String display() {
            return "integer";
        }

        @Override
        public Integer cast(double value) {
            return (int) value;
        }
    }

    /** Reads {@code on} and {@code off}. */
    private static final class OnOff extends SimpleArgumentType<JdaCommandSource, Boolean> {

        @Override
        public Boolean parse(
                @NotNull CommandContext<JdaCommandSource> context,
                @NotNull Argument<JdaCommandSource> argument,
                @NotNull String input
        ) {
            return input.equals("on");
        }
    }

    @Test
    void aWrappedTypeOfTheBotReadsTextAsBefore() {
        // Only that type knows what it reads, and a number option would not let "10k" through.
        for (ArgumentType<JdaCommandSource, ?> custom : List.of(new Thousands(), new ThousandsNumber(), new OnOff())) {
            var type = wrapped(custom);

            assertThat(optionOf(pathway().arguments(Argument.required("value", type))).getType())
                    .as(custom.getClass().getSimpleName()).isEqualTo(OptionType.STRING);
            assertThat(optionOf(pathway().withFlags(FlagArgumentBuilder.ofFlag("value", type))).getType())
                    .as(custom.getClass().getSimpleName()).isEqualTo(OptionType.STRING);
        }
        assertThat(optionOf(pathway().arguments(Argument.required("value", new Thousands()))).getType()).isEqualTo(OptionType.INTEGER);
    }

    @Test
    void aRangeIsNotPublishedForANumberTypeOfTheBot() {
        // The type may turn the entered number into another one, and the range checks that one.
        assertLimits(rangedOption(new ThousandsNumber(), NumericRange.of(1, 5)), OptionType.INTEGER, null, null);
    }

    @RootCommand("pay")
    public final class Pay {

        @Execute
        public void pay(JdaCommandSource source, @Named("sum") BigDecimal sum, @Named("serial") BigInteger serial) {
            calls.add(List.of(sum, serial));
        }
    }

    @Test
    void aDecimalKeepsEveryDigit() {
        invoker.register("pay", new Pay());

        invoker.invoke("pay", Map.of("sum", SlashInvoker.text("2.50"), "serial", SlashInvoker.integer(7)));

        assertThat(calls).containsExactly(List.of(new BigDecimal("2.50"), BigInteger.valueOf(7)));
    }

    // ---------------------------------------------------------------- overloads

    @Test
    void overloadsOfferTheValuesOfBoth() {
        var option = merged(text(List.of("a", "b")), text(List.of("b", "c")));

        assertThat(names(option)).containsExactly("a", "b", "c");
    }

    @Test
    void anOverloadThatTakesAnythingKeepsEverythingPossible() {
        var unlimited = Argument.<JdaCommandSource>requiredText("value").build();

        assertThat(merged(text(List.of("a", "b")), unlimited).getChoices()).isEmpty();
        assertThat(merged(unlimited, text(List.of("a", "b"))).getChoices()).isEmpty();
        assertLimits(merged(ranged(Integer.class, NumericRange.of(1, 5)), Argument.<JdaCommandSource>requiredInt("value").build()),
                OptionType.INTEGER, null, null);
    }

    @Test
    void togetherTheOverloadsMayHaveTooManyValues() {
        assertThat(merged(text(numbered(25)), text(List.of("one more"))).getChoices()).isEmpty();
    }

    @Test
    void overloadsWithDifferentRangesAllowBoth() {
        assertLimits(
                merged(ranged(Integer.class, NumericRange.of(1, 5)), ranged(Integer.class, NumericRange.of(10, 20))),
                OptionType.INTEGER, 1L, 20L);
        assertLimits(
                merged(ranged(Integer.class, NumericRange.of(1, 5)), ranged(Integer.class, NumericRange.min(3))),
                OptionType.INTEGER, 1L, null);
        assertLimits(
                merged(ranged(Integer.class, NumericRange.of(1, 5)), ranged(Double.class, NumericRange.of(1, 5))),
                OptionType.STRING, null, null);
    }

    @Test
    void overloadsOfDifferentTypesOfferTheirValuesAsText() {
        var number = Argument.required("value", ArgumentTypes.<JdaCommandSource, Integer>numeric(Integer.class))
                             .validate(new ConstrainedValueValidator<>(new LinkedHashSet<>(List.of("1", "2")), true)).build();

        var option = merged(number, text(List.of("all")));

        assertThat(option.getType()).isEqualTo(OptionType.STRING);
        assertThat(option.getChoices()).extracting(Choice::getAsString).containsExactly("1", "2", "all");
    }

    @Test
    void anOverloadWithHugeNumbersMakesTheOptionText() {
        var id = Argument.required("value", ArgumentTypes.<JdaCommandSource, Long>numeric(Long.class))
                         .validate(new ConstrainedValueValidator<>(Set.of("100000000000000001"), true)).build();

        var option = merged(id, Argument.<JdaCommandSource>requiredInt("value").build());

        assertThat(option.getType()).isEqualTo(OptionType.STRING);
        assertThat(option.getChoices()).isEmpty();
    }

    @Test
    void flagsOfDifferentPathwaysAreMergedToo() {
        var ab = flag(List.of("a", "b"));
        var cd = flag(List.of("c", "d"));
        var any = FlagArgumentBuilder.<JdaCommandSource, String>ofFlag("value", ArgumentTypes.string());

        assertThat(names(optionOf(withFlag("x", ab), withFlag("y", cd)))).containsExactly("a", "b", "c", "d");
        assertThat(optionOf(withFlag("x", ab), withFlag("y", any)).getChoices()).isEmpty();
        assertThat(optionOf(withFlag("x", ab), pathway().arguments(Argument.requiredText("value"))).getChoices()).isEmpty();
        assertThat(optionOf(pathway().arguments(text(List.of("a"))), withFlag("y", any)).getChoices()).isEmpty();
    }

    @Test
    void flagsOfDifferentTypesShareATextOption() {
        var number = FlagArgumentBuilder.<JdaCommandSource, Integer>ofFlag("value", ArgumentTypes.numeric(Integer.class));
        var id = FlagArgumentBuilder.ofFlag("value", wrapped(ArgumentTypes.numeric(Long.class)));
        var channel = FlagArgumentBuilder.<JdaCommandSource, TextChannel>ofFlag("value", new AnyTextChannel());
        var toggle = FlagArgumentBuilder.<JdaCommandSource, Boolean>ofSwitch("value");

        assertThat(optionOf(withFlag("x", number), withFlag("y", id)).getType()).isEqualTo(OptionType.STRING);
        assertThat(optionOf(withFlag("x", id), withFlag("y", number)).getType()).isEqualTo(OptionType.STRING);
        assertThat(optionOf(withFlag("x", channel), withFlag("y", number)).getType()).isEqualTo(OptionType.STRING);
        assertThat(optionOf(withFlag("x", number), withFlag("y", number)).getType()).isEqualTo(OptionType.INTEGER);
        assertThat(optionOf(pathway().arguments(Argument.requiredInt("value")), withFlag("y", id)).getType()).isEqualTo(OptionType.STRING);
        assertThat(optionOf(withFlag("x", toggle), withFlag("y", number)).getType()).as("a switch first").isEqualTo(OptionType.BOOLEAN);
        assertThat(optionOf(withFlag("x", number), withFlag("y", toggle)).getType()).as("a switch last").isEqualTo(OptionType.INTEGER);
    }

    private static final class AnyTextChannel extends SimpleArgumentType<JdaCommandSource, TextChannel> {

        @Override
        public TextChannel parse(
                @NotNull CommandContext<JdaCommandSource> context,
                @NotNull Argument<JdaCommandSource> argument,
                @NotNull String input
        ) {
            throw new UnsupportedOperationException();
        }
    }

    // ---------------------------------------------------------------- the whole command

    @ParameterizedTest
    @ValueSource(ints = {10, 25})
    void choicesNeverMakeACommandTooLongForDiscord(int subcommands) {
        var longNames = IntStream.range(0, 20).mapToObj(i -> "value-number-" + i).toList();
        var command = Command.create(invoker.imperat(), "big");
        for (int i = 0; i < subcommands; i++) {
            command.subCommand(Command.create(invoker.imperat(), "sub" + i)
                    .pathway(pathway().arguments(text(longNames), text("few", List.of("on", "off"))))
                    .build());
        }

        var subs = new SlashCommandMapper().mapCommand(command.build()).commandData().getSubcommands();

        boolean fits = subcommands == 10;
        assertThat(subs).hasSize(subcommands).allSatisfy(sub -> {
            assertThat(sub.getOptions().get(0).getChoices()).hasSize(fits ? 20 : 0);
            assertThat(names(sub.getOptions().get(1))).containsExactly("on", "off");
        });
    }

    @Test
    void theListWithTheMostTextIsLeftOutFirst() {
        var command = Command.create(invoker.imperat(), "big");
        var fewLongValues = IntStream.range(0, 5).mapToObj(i -> i + "x".repeat(99)).toList();
        for (int i = 0; i < 10; i++) {
            command.subCommand(Command.create(invoker.imperat(), "sub" + i)
                    .pathway(pathway().arguments(text("long", fewLongValues), text("many", numbered(20))))
                    .build());
        }

        var subs = new SlashCommandMapper().mapCommand(command.build()).commandData().getSubcommands();

        assertThat(subs).hasSize(10).allSatisfy(sub -> {
            assertThat(sub.getOptions().get(0).getChoices()).isEmpty();
            assertThat(sub.getOptions().get(1).getChoices()).hasSize(20);
        });
    }

    @RootCommand("theme")
    public static final class Theme {

        @SubCommand("set")
        public void set(JdaCommandSource source, @Named("color") Color color) {
        }
    }

    @RootCommand("theme")
    public static final class OtherTheme {

        @SubCommand("set")
        public void set(JdaCommandSource source, @Named("color") @Values({"RED", "BLUE"}) Color color) {
        }
    }

    @Test
    void discordIsToldWhenTheChoicesChange() throws InterruptedException {
        var jda = SlashInvoker.jda();
        var updates = new LinkedBlockingQueue<Collection<? extends CommandData>>();
        Mockito.when(jda.updateCommands().addCommands(Mockito.<Collection<CommandData>>any())).thenAnswer(call -> {
            updates.add(call.getArgument(0));
            var action = Mockito.mock(CommandListUpdateAction.class);
            Mockito.when(action.submit()).thenReturn(CompletableFuture.completedFuture(List.of()));
            return action;
        });
        var imperat = JdaImperat.builder(jda).build();

        imperat.registerCommand(new Theme());
        assertSent(updates, "RED", "GREEN", "BLUE");

        imperat.unregisterCommand("theme");
        imperat.registerCommand(new OtherTheme());
        assertSent(updates, "RED", "BLUE");
    }

    /** Waits for an update in which the command has these choices. */
    private static void assertSent(BlockingQueue<Collection<? extends CommandData>> updates, String... colors) throws InterruptedException {
        var sent = new ArrayList<List<String>>();
        while (!sent.contains(List.of(colors))) {
            var update = updates.poll(5, TimeUnit.SECONDS);
            assertThat(update).as("an update with %s after %s", List.of(colors), sent).isNotNull();
            update.forEach(command -> sent.add(names(((SlashCommandData) command).getSubcommands().get(0).getOptions().get(0))));
        }
    }

    // ---------------------------------------------------------------- helpers

    private Map<String, OptionData> options(Object command) {
        var fresh = JdaImperat.builder(SlashInvoker.jda()).build();
        fresh.registerCommand(command);
        var registered = fresh.getRegisteredCommands().iterator().next();
        return new SlashCommandMapper().mapCommand(registered).commandData().getOptions().stream()
                       .collect(Collectors.toMap(OptionData::getName, option -> option));
    }

    private static List<String> names(OptionData option) {
        return option.getChoices().stream().map(Choice::getName).toList();
    }

    @SuppressWarnings("unchecked")
    private static ArgumentType<JdaCommandSource, Enum<?>> enumType(Class<? extends Enum<?>> type) {
        return new EnumArgument<>((TypeWrap<Enum<?>>) (TypeWrap<?>) TypeWrap.of(type));
    }

    private List<String> choicesOf(ArgumentType<JdaCommandSource, ?> type) {
        return choicesOf(Argument.required("value", type).build());
    }

    private List<String> choicesOf(Argument<JdaCommandSource> argument) {
        return names(optionOf(pathway().arguments(argument)));
    }

    private static List<String> numbered(int count) {
        return IntStream.range(0, count).mapToObj(i -> "v" + i).toList();
    }

    private static Argument<JdaCommandSource> text(List<String> values) {
        return text("value", values);
    }

    private static Argument<JdaCommandSource> text(String name, List<String> values) {
        return Argument.<JdaCommandSource>requiredText(name)
                       .validate(new ConstrainedValueValidator<>(new LinkedHashSet<>(values), true)).build();
    }

    private static FlagArgumentBuilder<JdaCommandSource, String> flag(List<String> values) {
        var flag = FlagArgumentBuilder.<JdaCommandSource, String>ofFlag("value", ArgumentTypes.string());
        flag.validate(new ConstrainedValueValidator<>(new LinkedHashSet<>(values), true));
        return flag;
    }

    private static <N extends Number> Argument<JdaCommandSource> ranged(Class<N> number, NumericRange range) {
        return NumericArgumentDecorator.decorate(Argument.required("value", ArgumentTypes.<JdaCommandSource, N>numeric(number)).build(), range);
    }

    private OptionData rangedOption(ArgumentType<JdaCommandSource, ?> type, NumericRange range, String... values) {
        var argument = Argument.required("value", type);
        if (values.length > 0) {
            argument.validate(new ConstrainedValueValidator<>(new LinkedHashSet<>(List.of(values)), true));
        }
        return optionOf(pathway().arguments(NumericArgumentDecorator.decorate(argument.build(), range)));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ArgumentType<JdaCommandSource, ?> numericOf(Class<?> number) {
        return ArgumentTypes.numeric((Class) number);
    }

    private static <T> ArgumentType<JdaCommandSource, java.util.Optional<T>> wrapped(ArgumentType<JdaCommandSource, T> type) {
        return ArgumentTypes.optional(new TypeWrap<java.util.Optional<T>>() {
        }, type);
    }

    /** The option that two overloads share. The further argument only keeps their syntaxes apart. */
    private OptionData merged(Argument<JdaCommandSource> first, Argument<JdaCommandSource> second) {
        return optionOf(
                pathway().arguments(Argument.<JdaCommandSource>requiredText("x").build(), first),
                pathway().arguments(Argument.<JdaCommandSource>requiredBoolean("y").build(), second));
    }

    private static CommandPathway.Builder<JdaCommandSource> withFlag(
            String argument, FlagArgumentBuilder<JdaCommandSource, ?> flag
    ) {
        return pathway().arguments(Argument.requiredText(argument)).withFlags(flag);
    }

    private static CommandPathway.Builder<JdaCommandSource> pathway() {
        return CommandPathway.<JdaCommandSource>builder().execute((source, context) -> {
        });
    }

    @SafeVarargs
    private OptionData optionOf(CommandPathway.Builder<JdaCommandSource>... pathways) {
        var command = Command.create(invoker.imperat(), "command");
        for (var pathway : pathways) {
            command.pathway(pathway);
        }
        return new SlashCommandMapper().mapCommand(command.build()).commandData().getOptions().stream()
                       .filter(option -> option.getName().equals("value"))
                       .findFirst().orElseThrow();
    }

    private static void assertLimits(OptionData option, OptionType type, Number min, Number max) {
        assertThat(option.getType()).as("type of %s", option.getName()).isEqualTo(type);
        assertThat(option.getMinValue()).as("minimum of %s", option.getName()).isEqualTo(min);
        assertThat(option.getMaxValue()).as("maximum of %s", option.getName()).isEqualTo(max);
    }
}
