package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static studio.mevera.imperat.FakeAutoComplete.Option.of;
import static studio.mevera.imperat.FakeAutoComplete.Option.text;

import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent;
import net.dv8tion.jda.api.exceptions.ErrorResponseException;
import net.dv8tion.jda.api.interactions.commands.Command.Choice;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.requests.ErrorResponse;
import net.dv8tion.jda.api.requests.RestAction;
import net.dv8tion.jda.api.utils.messages.MessageCreateData;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.Mockito;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.Range;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.annotations.types.Values;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.ArgumentTypes;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.command.suggestions.AutoCompleter;
import studio.mevera.imperat.command.suggestions.FuzzyAutoCompleter;
import studio.mevera.imperat.command.suggestions.Suggestion;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.NamedArgumentInput;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.exception.CommandException;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@DisplayName("Autocomplete of slash command options")
@Timeout(30)
final class SlashAutoCompleteTest {

    private static final String LONGEST = "x".repeat(100);

    private final List<Throwable> printed = new CopyOnWriteArrayList<>();
    private final java.util.Set<String> denied = ConcurrentHashMap.newKeySet();
    private final SlashInvoker invoker = new SlashInvoker(builder());

    private JdaConfigBuilder<JdaCommandSource> builder() {
        return JdaImperat.builder(SlashInvoker.jda())
                       .throwablePrinter(printed::add)
                       .permissionChecker((source, permission) -> source.user() != null && !denied.contains(permission));
    }

    enum Letter {
        A, B, C, D, E, F, G, H, I, J, K, L, M, N, O, P, Q, R, S, T, U, V, W, X, Y, ZA, ZB
    }

    enum Size {
        SMALL, LARGE
    }

    record Arena(String name) {

    }

    private static final class ArenaArgument extends SimpleArgumentType<JdaCommandSource, Arena> {

        private ArenaArgument() {
            addStaticSuggestions("desert", "forest");
        }

        @Override
        public Arena parse(
                @NotNull CommandContext<JdaCommandSource> context, @NotNull Argument<JdaCommandSource> argument, @NotNull String input
        ) {
            return new Arena(input);
        }
    }

    // ---------------------------------------------------------------- which options

    @RootCommand("shop")
    public static class Shop {

        @Execute
        public void buy(
                JdaCommandSource source,
                @Named("item") @Suggest({"apple", "pear"}) String item,
                @Named("amount") @Suggest({"1", "64"}) int amount,
                @Named("price") @Suggest({"0.5", "2"}) double price,
                @Named("letter") Letter letter,
                @Named("size") Size size,
                @Named("color") @Values({"red", "blue"}) String color,
                @Named("rank") @Values("1|2|3|4|5|6|7|8|9|10|11|12|13|14|15|16|17|18|19|20|21|22|23|24|25|26") int rank,
                @Named("buyer") @Suggest("me") User buyer,
                @Named("gift") @Suggest("true") boolean gift,
                @Named("text") String text,
                @Named("count") int count,
                @Named("stars") @Range(min = 1, max = 5) int stars,
                @Named("points") @Range(min = 1, max = 5) @Suggest("3") int points,
                @Flag("coupon") @Suggest("SALE") String coupon,
                @Flag("bag") Letter bag,
                @Flag("note") String note,
                @Switch("quick") boolean quick
        ) {
        }
    }

    @Test
    void optionsWithSuggestionsAskForThem() {
        var options = options(new Shop());

        assertThat(options.values().stream().filter(OptionData::isAutoComplete).map(OptionData::getName))
                .containsExactlyInAnyOrder("item", "amount", "price", "letter", "rank", "points", "coupon", "bag");
        assertThat(options.values()).noneMatch(option -> option.isAutoComplete() && !option.getChoices().isEmpty());
        assertThat(options.get("size").getChoices()).hasSize(2);
        assertThat(options.get("color").getChoices()).hasSize(2);
        assertThat(options.get("points").getMaxValue()).isEqualTo(5L);
    }

    @RootCommand("fight")
    public static class Fight {

        @Execute
        public void fight(
                JdaCommandSource source,
                @Named("arena") Arena arena,
                @Named("next") java.util.Optional<Arena> next,
                @Named("last") CompletableFuture<Arena> last,
                @Named("rounds") java.util.Optional<Integer> rounds,
                @Flag("bonus") Arena bonus
        ) {
        }
    }

    @Test
    void theSuggestionsOfATypeCount() {
        var invoker = new SlashInvoker(builder().argType(Arena.class, new ArenaArgument()));
        invoker.register("fight", new Fight());

        var options = optionsOf(invoker.imperat().getSlashMapping("fight"));
        assertThat(options.values().stream().filter(OptionData::isAutoComplete).map(OptionData::getName))
                .containsExactlyInAnyOrder("arena", "next", "last", "bonus");
        for (String name : List.of("arena", "next", "last", "bonus")) {
            assertThat(fill(invoker, "fight", text(name, "de").focused()).awaitNames()).as(name).containsExactly("desert");
        }
    }

    @Test
    void aMappedTypeKeepsOrReplacesTheSuggestions() {
        var plain = ArgumentTypes.<JdaCommandSource, Integer>numeric(Integer.class).map(Arena.class, number -> new Arena("" + number));
        var command = Command.create(invoker.imperat(), "map")
                              .pathway(CommandPathway.<JdaCommandSource>builder()
                                               .arguments(
                                                       Argument.required("plain", plain).build(),
                                                       Argument.required("own", plain.withSuggestions((context, argument) -> List.of("7", "x")))
                                                               .build())
                                               .execute((source, context) -> {}))
                              .build();
        invoker.register(command);

        var options = optionsOf(invoker.imperat().getSlashMapping("map"));
        assertThat(options.get("plain").isAutoComplete()).isFalse();
        assertThat(options.get("own").isAutoComplete()).isTrue();
        assertThat(fill("map", of(OptionType.INTEGER, "own", "").focused()).awaitNames()).containsExactly("7");
    }

    @RootCommand("huge")
    public static class TooLongForChoices {

        @Execute
        public void run(
                JdaCommandSource source,
                @Named("a") @Values(HUNDREDS) String a,
                @Named("b") @Values(HUNDREDS) String b,
                @Named("c") @Values(HUNDREDS) String c
        ) {
        }

        private static final String TEN = "0123456789";
        private static final String NINETY = TEN + TEN + TEN + TEN + TEN + TEN + TEN + TEN + TEN;
        private static final String HUNDREDS = "a" + NINETY + "|b" + NINETY + "|c" + NINETY + "|d" + NINETY + "|e" + NINETY
                                                       + "|f" + NINETY + "|g" + NINETY + "|h" + NINETY + "|i" + NINETY + "|j" + NINETY
                                                       + "|k" + NINETY + "|l" + NINETY + "|m" + NINETY + "|n" + NINETY + "|o" + NINETY;
    }

    @Test
    void choicesThatMakeTheCommandTooLongAreSuggestedInstead() {
        var options = options(new TooLongForChoices());

        assertThat(options.values()).anyMatch(OptionData::isAutoComplete)
                .allMatch(option -> option.isAutoComplete() == option.getChoices().isEmpty());
    }

    @Test
    void discordGetsTheChangedDefinition() {
        invoker.imperat().registerSimpleCommand(textCommand("edit", false));
        awaitAutoComplete("edit", false);

        invoker.imperat().unregisterCommand("edit");
        invoker.imperat().registerSimpleCommand(textCommand("edit", true));

        awaitAutoComplete("edit", true);
        assertThat(fill("edit", text("text", "").focused()).awaitNames()).containsExactly("hello");
    }

    private Command<JdaCommandSource> textCommand(String name, boolean suggesting) {
        var argument = Argument.<JdaCommandSource>requiredText("text");
        if (suggesting) {
            argument.suggest("hello");
        }
        return Command.create(invoker.imperat(), name)
                       .pathway(CommandPathway.<JdaCommandSource>builder().arguments(argument.build()).execute((source, context) -> {}))
                       .build();
    }

    private void awaitAutoComplete(String command, boolean expected) {
        await(() -> {
            var mapping = invoker.imperat().getSlashMapping(command);
            return mapping != null && optionsOf(mapping).get("text").isAutoComplete() == expected;
        });
    }

    // ---------------------------------------------------------------- what the member sees

    @Test
    void theListIsFilteredByTheTextSoFar() {
        invoker.register("shop", new Shop());

        assertThat(fill("shop", text("item", "").focused()).awaitNames()).containsExactly("apple", "pear");
        assertThat(fill("shop", text("item", "P").focused()).awaitNames()).containsExactly("pear");
        assertThat(fill("shop", text("item", "q").focused()).awaitNames()).isEmpty();
        assertThat(fill("shop", text("letter", "z").focused()).awaitNames()).containsExactly("ZA", "ZB");
        assertThat(fill("shop", text("coupon", "sa").focused()).awaitNames()).containsExactly("SALE");
        assertThat(fill("shop", text("bag", "Z").focused()).awaitNames()).containsExactly("ZA", "ZB");
        assertThat(fill("shop", text("letter", "").focused()).awaitNames()).hasSize(25).startsWith("A", "B");
        assertThat(printed).isEmpty();
    }

    @Test
    void numbersAreSentAsNumbers() {
        invoker.register("shop", new Shop());

        assertThat(fill("shop", of(OptionType.INTEGER, "amount", "6").focused()).awaitAnswer())
                .extracting(Choice::getName, Choice::getType, Choice::getAsLong)
                .containsExactly(tuple("64", OptionType.INTEGER, 64L));
        assertThat(fill("shop", of(OptionType.NUMBER, "price", "").focused()).awaitAnswer())
                .extracting(Choice::getName, Choice::getType, Choice::getAsDouble)
                .containsExactly(tuple("0.5", OptionType.NUMBER, 0.5), tuple("2", OptionType.NUMBER, 2.0));
    }

    @Test
    void onlyWhatDiscordTakesIsSent() {
        var texts = Arrays.asList("a", null, "", " ", "b", "a", "A", LONGEST, LONGEST + "x");
        assertThat(SlashAutoCompleter.toChoices(Suggestion.fromValues(texts), OptionType.STRING)).extracting(Choice::getAsString)
                .containsExactly("a", "b", LONGEST);

        var numbers = List.of("1", "one", "1", "01", "2.5", "9007199254740993", "-3");
        assertThat(SlashAutoCompleter.toChoices(Suggestion.fromValues(numbers), OptionType.INTEGER)).extracting(Choice::getAsLong).containsExactly(1L, -3L);
        var decimals = List.of("1", "1.0", "NaN", "Infinity", "2.5", "x");
        assertThat(SlashAutoCompleter.toChoices(Suggestion.fromValues(decimals), OptionType.NUMBER)).extracting(Choice::getAsDouble).containsExactly(1.0, 2.5);

        var many = IntStream.range(0, 100).mapToObj(number -> number < 10 ? "0" : "" + number).toList();
        assertThat(SlashAutoCompleter.toChoices(Suggestion.fromValues(many), OptionType.STRING)).hasSize(25);
    }

    @Test
    void tooltipsAreInTheNameOfTheChoice() {
        var suggestions = List.of(
                Suggestion.of("archer", "A bow and 64 arrows"),
                Suggestion.of("miner"),
                Suggestion.of("long", "y".repeat(200)),
                Suggestion.of("emoji", "x".repeat(90) + "\uD83C\uDFF9\uD83C\uDFF9"),
                Suggestion.of(LONGEST, "no room left")
        );

        var choices = SlashAutoCompleter.toChoices(suggestions, OptionType.STRING);

        assertThat(choices).extracting(Choice::getAsString).containsExactly("archer", "miner", "long", "emoji", LONGEST);
        assertThat(choices).extracting(Choice::getName).containsExactly(
                "archer - A bow and 64 arrows",
                "miner",
                "long - " + "y".repeat(92) + "…",
                "emoji - " + "x".repeat(90) + "…",
                "x".repeat(99) + "…"
        );
        assertThat(SlashAutoCompleter.toChoices(List.of(Suggestion.of("5", "five")), OptionType.INTEGER))
                .singleElement()
                .satisfies(choice -> {
                    assertThat(choice.getName()).isEqualTo("5 - five");
                    assertThat(choice.getAsLong()).isEqualTo(5);
                });
    }

    @RootCommand("kit")
    public static class Kit {

        @Execute
        public void give(
                JdaCommandSource source,
                @Named("name") @SuggestionProvider(Kits.class) String name,
                @Named("amount") @Optional Integer amount
        ) {
        }
    }

    public static final class Kits implements studio.mevera.imperat.providers.TooltipSuggestionProvider<JdaCommandSource> {

        @Override
        public List<Suggestion> provideSuggestions(SuggestionContext<JdaCommandSource> context, Argument<JdaCommandSource> argument) {
            return List.of(Suggestion.of("archer", "A bow and 64 arrows"), Suggestion.of("miner"));
        }
    }

    @Test
    void aMemberSeesTheTooltipsOfAProvider() {
        invoker.register("kit", new Kit());

        assertThat(fill(invoker, "kit", text("name", "a").focused()).awaitNames()).containsExactly("archer - A bow and 64 arrows");
    }

    /** Discord sends the other options as they are, so a number may still be unfinished. */
    @Test
    void anotherOptionThatIsNotFinishedDoesNoHarm() {
        invoker.register("kit", new Kit());

        var event = fill(invoker, "kit", of(OptionType.INTEGER, "amount", "1x"), text("name", "m").focused());

        assertThat(event.awaitNames()).containsExactly("miner");
        assertThat(printed).isEmpty();
    }

    public static final class Context implements studio.mevera.imperat.providers.SuggestionProvider<JdaCommandSource> {

        static final AtomicReference<SuggestionContext<JdaCommandSource>> SEEN = new AtomicReference<>();
        static final AtomicReference<Thread> THREAD = new AtomicReference<>();

        @Override
        public List<String> provide(SuggestionContext<JdaCommandSource> context, Argument<JdaCommandSource> argument) {
            SEEN.set(context);
            THREAD.set(Thread.currentThread());
            return List.of("found");
        }
    }

    @RootCommand("role")
    public static class Role {

        @SubCommand("give")
        public void give(
                JdaCommandSource source,
                @Named("user") User user,
                @Named("days") int days,
                @Named("Reason") @SuggestionProvider(Context.class) String reason,
                @Flag("by") String by,
                @Switch("silent") boolean silent,
                @Switch("force") boolean force
        ) {
        }
    }

    @Test
    void aProviderSeesTheOtherOptionsLikeInATypedLine() {
        invoker.register("role", new Role());

        var event = fill("role give",
                of(OptionType.USER, "user", "80351110224678912"), of(OptionType.INTEGER, "days", 7),
                of(OptionType.BOOLEAN, "silent", true), of(OptionType.BOOLEAN, "force", false),
                text("reason", "fo").focused(), text("by", "the staff"));

        assertThat(event.awaitNames()).containsExactly("found");
        var context = Context.SEEN.get();
        assertThat(context.arguments()).containsExactly(
                "give", "80351110224678912", "7", "-by", "the staff", "-silent", "fo");
        assertThat(context.getArgToComplete().value()).isEqualTo("fo");
        assertThat(((NamedArgumentInput) context.arguments()).value("by")).isEqualTo("the staff");
        assertThat(context.command().getName()).isEqualTo("role");
        assertThat(Context.THREAD.get()).isNotSameAs(Thread.currentThread());
        assertThat(printed).isEmpty();
    }

    @Test
    void theSourceIsTheMemberButCannotAnswer() {
        invoker.register("role", new Role());
        var event = fill("role give", text("reason", "").focused());
        event.awaitAnswer();

        var source = Context.SEEN.get().source();
        assertThat(source.isAutoComplete()).isTrue();
        assertThat(source.isSlash() || source.isMessage()).isFalse();
        assertThat(source.autoCompleteEvent()).isSameAs(event);
        assertThat(source.origin()).isSameAs(event);
        assertThat(source.slashEvent()).isNull();
        assertThat(source.user()).isSameAs(event.getUser());
        assertThat(source.jda()).isSameAs(event.getJDA());
        assertThat(source.channel()).isSameAs(event.getChannel());
        assertThat(source.member()).isNull();
        assertThat(source.guild()).isNull();
        assertThat(source.commandPath()).isEqualTo("role give");
        assertThat(source.findUser(5)).isSameAs(event.getJDA().getUserById(5));

        source.reply("text");
        source.warn("text");
        source.error("text");
        var data = MessageCreateData.fromContent("text");
        assertThat(source.send(data)).isCompletedExceptionally();
        assertThat(source.sendPrivately(data)).isCompletedExceptionally();
        assertThat(event.answers()).isEqualTo(1);
    }

    @RootCommand("find")
    public static class Overloads {

        @Execute
        public void byId(JdaCommandSource source, @Named("what") @Suggest({"1", "2"}) int id) {
        }

        @Execute
        public void byName(
                JdaCommandSource source,
                @Named("what") @Suggest({"one", "two"}) @Permission("find.name") String name,
                @Named("where") @Values({"here", "there"}) String place
        ) {
        }
    }

    @Test
    void overloadsShareAnOption() {
        invoker.register("find", new Overloads());
        var options = optionsOf(invoker.imperat().getSlashMapping("find"));
        assertThat(options.get("what").getType()).isEqualTo(OptionType.STRING);
        assertThat(options.get("what").isAutoComplete()).isTrue();
        assertThat(options.get("where").isAutoComplete()).isFalse();

        assertThat(fill("find", text("what", "").focused()).awaitNames()).containsExactlyInAnyOrder("1", "2", "one", "two");
        assertThat(fill("find", text("what", "").focused(), text("where", "here")).awaitNames()).containsExactly("one", "two");
        denied.add("find.name");
        assertThat(fill("find", text("what", "").focused()).awaitNames()).containsExactly("1", "2");
    }

    @RootCommand("lookup")
    public static class SameOption {

        @Execute
        public void open(JdaCommandSource source, @Named("t") @Suggest("public") String t) {
        }

        @Execute
        @Permission("staff")
        public void staff(JdaCommandSource source, @Named("t") @Suggest("secret") String t, @Named("n") int n) {
        }
    }

    @Test
    void anOverloadWithTheSameOptionDoesNotGiveAwayItsValues() {
        invoker.register("lookup", new SameOption());

        assertThat(fill("lookup", text("t", "").focused()).awaitNames()).containsExactlyInAnyOrder("public", "secret");
        denied.add("staff");
        assertThat(fill("lookup", text("t", "").focused()).awaitNames()).containsExactly("public");
        assertThat(fill("lookup", text("t", "").focused(), of(OptionType.INTEGER, "n", 1)).awaitNames()).isEmpty();
    }

    public static final class Reasons implements studio.mevera.imperat.providers.SuggestionProvider<JdaCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<JdaCommandSource> context, Argument<JdaCommandSource> argument) {
            String days = context.arguments().get(1);
            return List.of(days.isEmpty() ? "choose days first" : "for " + Integer.parseInt(days) + " days");
        }
    }

    @RootCommand("ban")
    public static class Ban {

        @Execute
        public void ban(
                JdaCommandSource source,
                @Named("user") String user,
                @Named("days") int days,
                @Flag("reason") @SuggestionProvider(Reasons.class) String reason
        ) {
        }
    }

    @Test
    void optionsCanBeFilledInInAnyOrder() {
        invoker.register("ban", new Ban());

        assertThat(fill("ban", text("user", "bob"), text("reason", "").focused()).awaitNames())
                .containsExactly("choose days first");
        assertThat(fill("ban", text("reason", "").focused()).awaitNames()).containsExactly("choose days first");
        assertThat(fill("ban", text("reason", "").focused(), of(OptionType.INTEGER, "days", 3)).awaitNames())
                .containsExactly("for 3 days");
        assertThat(printed).isEmpty();
    }

    @RootCommand("secrets")
    @Permission("secrets")
    public static class Secrets {

        @Execute
        public void show(JdaCommandSource source, @Named("name") @SuggestionProvider(Context.class) String name) {
        }
    }

    @Test
    void membersWithoutPermissionGetAnEmptyList() {
        invoker.register("secrets", new Secrets());
        assertThat(fill("secrets", text("name", "").focused()).awaitNames()).containsExactly("found");

        denied.add("secrets");
        Context.SEEN.set(null);
        assertThat(fill("secrets", text("name", "").focused()).awaitNames()).isEmpty();
        assertThat(Context.SEEN.get()).as("the provider is not even asked").isNull();
    }

    @Test
    void theAutoCompleterOfTheBotIsUsed() {
        var invoker = new SlashInvoker(builder().autoCompleterFactory(FuzzyAutoCompleter::new));
        invoker.register("shop", new Shop());

        assertThat(fill(invoker, "shop", text("item", "EA").focused()).awaitNames()).containsExactly("pear");
    }

    @RootCommand("plain")
    public static class Plain {

        @Execute
        public void run(JdaCommandSource source, @Named("text") String text, @Named("number") @Optional Integer number) {
        }
    }

    @Test
    void withoutAProviderNothingIsMadeUp() {
        invoker.register("plain", new Plain());

        assertThat(fill("plain", text("text", "").focused()).awaitAnswer()).isEmpty();
        assertThat(fill("plain", of(OptionType.INTEGER, "number", "").focused()).awaitAnswer()).isEmpty();
    }

    @Test
    void anOlderFormOfTheCommandGetsAnEmptyList() {
        invoker.register("plain", new Plain());

        assertThat(fill("plain", text("gone", "").focused()).awaitAnswer()).isEmpty();
        assertThat(fill("plain sub", text("text", "").focused()).awaitAnswer()).isEmpty();
        assertThat(printed).isEmpty();
    }

    // ---------------------------------------------------------------- late and failed answers

    public static final class Pending implements studio.mevera.imperat.providers.SuggestionProvider<JdaCommandSource> {

        static final AtomicReference<Supplier<CompletableFuture<List<String>>>> ANSWER = new AtomicReference<>();

        @Override
        public List<String> provide(SuggestionContext<JdaCommandSource> context, Argument<JdaCommandSource> argument) {
            throw new AssertionError("blocks");
        }

        @Override
        public CompletableFuture<List<String>> provideAsynchronously(
                SuggestionContext<JdaCommandSource> context, Argument<JdaCommandSource> parameter
        ) {
            return ANSWER.get().get();
        }
    }

    @RootCommand("slow")
    public static class Slow {

        @Execute
        public void run(JdaCommandSource source, @Named("name") @SuggestionProvider(Pending.class) String name) {
        }
    }

    private FakeAutoComplete fillSlow(Supplier<CompletableFuture<List<String>>> answer) {
        if (invoker.imperat().getCommand("slow") == null) {
            invoker.register("slow", new Slow());
        }
        Pending.ANSWER.set(answer);
        return fill("slow", text("name", "").focused());
    }

    @Test
    void anAsynchronousProviderAnswersLater() {
        var pending = new CompletableFuture<List<String>>();
        var event = fillSlow(() -> pending);

        assertThat(event.answers()).isZero();
        pending.complete(List.of("late"));
        assertThat(event.awaitNames()).containsExactly("late");
    }

    @Test
    void aFailureIsReportedAndEndsTheWaiting() {
        var failure = new IllegalStateException("no database");

        assertThat(fillSlow(() -> CompletableFuture.failedFuture(failure)).awaitAnswer()).isEmpty();
        assertThat(printed).singleElement().satisfies(error -> assertThat(error).hasRootCause(failure));
        printed.clear();
        assertThat(fillSlow(() -> {
            throw failure;
        }).awaitAnswer()).isEmpty();
        assertThat(printed).singleElement().satisfies(error -> assertThat(error).hasRootCause(failure));
    }

    @Test
    void aFailureGoesToTheErrorHandlers() {
        var handled = new CopyOnWriteArrayList<Throwable>();
        var invoker = new SlashInvoker(builder().exceptionHandler(CommandException.class, (error, context) -> {
            handled.add(error);
            context.source().error("no");
        }));
        invoker.register("slow", new Slow());
        var failure = new CommandException("refused");
        Pending.ANSWER.set(() -> CompletableFuture.failedFuture(failure));

        assertThat(fill(invoker, "slow", text("name", "").focused()).awaitAnswer()).isEmpty();
        assertThat(handled).containsExactly(failure);
        assertThat(printed).isEmpty();
    }

    @Test
    void aProviderThatTakesTooLongIsNotWaitedFor() {
        var pending = new CompletableFuture<List<String>>();
        long start = System.nanoTime();
        var event = fillSlow(() -> pending);

        assertThat(event.awaitAnswer()).isEmpty();
        assertThat(System.nanoTime() - start).isBetween(TimeUnit.SECONDS.toNanos(2), TimeUnit.SECONDS.toNanos(8));
        pending.complete(List.of("late"));
        assertThat(event.answers()).isEqualTo(1);

        var failing = new CompletableFuture<List<String>>();
        fillSlow(() -> failing).awaitAnswer();
        failing.completeExceptionally(new IllegalStateException("timed out"));
        await(() -> !printed.isEmpty());
        assertThat(printed).hasSize(1);
    }

    @Test
    void aBrokenAutoCompleterDoesNotReachJda() {
        var broken = new SlashInvoker(builder().autoCompleterFactory(command -> new AutoCompleter<>(command) {
            @Override
            public CompletableFuture<List<String>> autoComplete(SuggestionContext<JdaCommandSource> context) {
                throw new IllegalStateException("broken");
            }
        }));
        broken.register("plain", new Plain());

        assertThat(fill(broken, "plain", text("text", "").focused()).awaitAnswer()).isEmpty();
        assertThat(printed).hasSize(1);
    }

    @Test
    void theSuggestionExecutorDecidesAboutTheThread() {
        var direct = new SlashInvoker(builder().suggestionExecutor(Runnable::run));
        direct.register("slow", new Slow());
        var askedOn = new AtomicReference<Thread>();
        Pending.ANSWER.set(() -> {
            askedOn.set(Thread.currentThread());
            return CompletableFuture.completedFuture(List.of("now"));
        });

        var event = fill(direct, "slow", text("name", "").focused());

        assertThat(event.answers()).isEqualTo(1);
        assertThat(event.awaitNames()).containsExactly("now");
        assertThat(askedOn).hasValue(Thread.currentThread());
    }

    @Test
    void anExecutorThatIsShutDownEndsTheWaiting() {
        var executor = Executors.newSingleThreadExecutor();
        executor.shutdown();
        var stopped = new SlashInvoker(builder().suggestionExecutor(executor));
        stopped.register("plain", new Plain());

        var event = fill(stopped, "plain", text("text", "").focused());

        assertThat(event.answers()).isEqualTo(1);
        assertThat(event.awaitAnswer()).isEmpty();
        assertThat(printed).hasSize(1);
    }

    @Test
    void onlyAnAnswerThatIsTooLateIsRefusedSilently() {
        invoker.register("shop", new Shop());
        var reported = new CopyOnWriteArrayList<Throwable>();
        var defaultFailure = RestAction.getDefaultFailure();
        RestAction.setDefaultFailure(reported::add);
        try {
            fillRefused(ErrorResponse.UNKNOWN_INTERACTION).awaitAnswer();
            assertThat(reported).isEmpty();

            fillRefused(ErrorResponse.INVALID_FORM_BODY).awaitAnswer();
            assertThat(reported).hasSize(1);
        } finally {
            RestAction.setDefaultFailure(defaultFailure);
        }
        assertThat(printed).isEmpty();
    }

    private FakeAutoComplete fillRefused(ErrorResponse reason) {
        var refusal = Mockito.mock(ErrorResponseException.class);
        Mockito.when(refusal.getErrorResponse()).thenReturn(reason);
        var event = FakeAutoComplete.of("shop", text("item", "").focused()).refusing(refusal);
        new JdaSlashCommandListener(invoker.imperat()).onEvent(event);
        return event;
    }

    @Test
    void commandsAndAnswersOfOtherListenersAreLeftAlone() throws InterruptedException {
        invoker.register("shop", new Shop());

        var unknown = fill("other", text("item", "").focused());
        var answered = FakeAutoComplete.of("shop", text("item", "").focused()).alreadyAnswered();
        new JdaSlashCommandListener(invoker.imperat()).onEvent(answered);

        fill("shop", text("item", "").focused()).awaitAnswer();
        TimeUnit.MILLISECONDS.sleep(100);
        assertThat(unknown.answers()).isZero();
        assertThat(answered.answers()).isZero();
        assertThat(printed).isEmpty();
    }

    @Test
    void theRegisteredListenerGetsTheEvents() {
        var jda = SlashInvoker.jda();
        var listeners = new CopyOnWriteArrayList<>();
        Mockito.doAnswer(call -> listeners.addAll(Arrays.asList(call.getArguments()))).when(jda).addEventListener(Mockito.any(Object[].class));
        var invoker = new SlashInvoker(JdaImperat.builder(jda));
        invoker.register("shop", new Shop());

        var event = FakeAutoComplete.of("shop", text("item", "a").focused());
        assertThat(listeners).hasSize(1);
        ((net.dv8tion.jda.api.hooks.EventListener) listeners.get(0)).onEvent(event);
        assertThat(event.awaitNames()).containsExactly("apple");
        assertThat(event).isInstanceOf(CommandAutoCompleteInteractionEvent.class);
    }

    // ---------------------------------------------------------------- helpers

    private FakeAutoComplete fill(String path, FakeAutoComplete.Option... options) {
        return fill(invoker, path, options);
    }

    private static FakeAutoComplete fill(SlashInvoker invoker, String path, FakeAutoComplete.Option... options) {
        var event = FakeAutoComplete.of(path, options);
        new JdaSlashCommandListener(invoker.imperat()).onEvent(event);
        return event;
    }

    private Map<String, OptionData> options(Object command) {
        String name = command.getClass().getAnnotation(RootCommand.class).value()[0];
        invoker.register(name, command);
        return optionsOf(invoker.imperat().getSlashMapping(name));
    }

    private static Map<String, OptionData> optionsOf(SlashCommandMapper.SlashMapping mapping) {
        return mapping.commandData().getOptions().stream().collect(Collectors.toMap(OptionData::getName, option -> option));
    }

    private static void await(Supplier<Boolean> condition) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.get()) {
            assertThat(System.nanoTime()).isLessThan(deadline);
            Thread.onSpinWait();
        }
    }
}
