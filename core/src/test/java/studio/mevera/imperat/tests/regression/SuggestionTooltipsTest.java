package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.ArgumentBuilder;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.command.suggestions.AutoCompleter;
import studio.mevera.imperat.command.suggestions.NativeAutoCompleterFactory;
import studio.mevera.imperat.command.suggestions.Suggestion;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.providers.SuggestionProvider;
import studio.mevera.imperat.providers.TooltipSuggestionProvider;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

/** A tooltip reaches those who ask for it from wherever a provider is used, and nobody else notices it. */
@Timeout(20)
class SuggestionTooltipsTest {

    private static final TestCommandSource SOURCE = new TestCommandSource(System.out);
    private static final Suggestion ARCHER = Suggestion.of("archer", "A bow");
    private static final Suggestion MINER = Suggestion.of("miner", "A pickaxe");
    private static final Suggestion PLAIN = Suggestion.of("plain");

    /** Only has the one method that its interface asks for. */
    public static final class Kits implements TooltipSuggestionProvider<TestCommandSource> {

        @Override
        public List<Suggestion> provideSuggestions(SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument) {
            return List.of(ARCHER, MINER, PLAIN);
        }
    }

    /** Answers on another thread, and must only be asked there. */
    public static final class KitDatabase implements TooltipSuggestionProvider<TestCommandSource> {

        @Override
        public List<Suggestion> provideSuggestions(SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument) {
            throw new AssertionError("the asynchronous method is overridden");
        }

        @Override
        public CompletableFuture<List<Suggestion>> provideSuggestionsAsynchronously(
                SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument
        ) {
            return CompletableFuture.supplyAsync(() -> List.of(ARCHER, MINER, PLAIN));
        }
    }

    /** As before 4.5.0. */
    private static class OldProvider implements SuggestionProvider<TestCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument) {
            return List.of("blocking");
        }
    }

    private static class OldDatabase extends OldProvider {

        @Override
        public CompletableFuture<List<String>> provideAsynchronously(
                SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument
        ) {
            return CompletableFuture.supplyAsync(() -> Arrays.asList("alice", null, "bob"));
        }
    }

    record Kit(String name) {

    }

    private static final class KitArgument extends SimpleArgumentType<TestCommandSource, Kit> {

        private final SuggestionProvider<TestCommandSource> provider;

        private KitArgument(SuggestionProvider<TestCommandSource> provider) {
            this.provider = provider;
        }

        @Override
        public Kit parse(
                @NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument, @NotNull String input
        ) {
            return new Kit(input);
        }

        @Override
        public SuggestionProvider<TestCommandSource> getSuggestionProvider() {
            return provider;
        }
    }

    @RootCommand("kit")
    public static class KitCommand {

        @Execute
        public void run(
                TestCommandSource source,
                @Named("kit") @studio.mevera.imperat.annotations.types.SuggestionProvider(Kits.class) String kit,
                @Flag("with") @studio.mevera.imperat.annotations.types.SuggestionProvider(KitDatabase.class) String with,
                @Flag("type") Kit type
        ) {
        }
    }

    @RootCommand("maybe")
    public static class OptionalCommand {

        @Execute
        public void run(TestCommandSource source, @Named("kit") Optional<Kit> kit) {
        }
    }

    @RootCommand("future")
    public static class FutureCommand {

        @Execute
        public void run(TestCommandSource source, @Named("kit") CompletableFuture<Kit> kit) {
        }
    }

    @RootCommand("fixed")
    public static class FixedCommand {

        @Execute
        public void run(TestCommandSource source, @Named("kit") @Suggest({"one", "two"}) Kit kit) {
        }
    }

    public static final class TagSuggestions implements TooltipSuggestionProvider<TestCommandSource> {

        @Override
        public List<Suggestion> provideSuggestions(SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument) {
            return List.of(Suggestion.of("archer", "a tag"));
        }
    }

    @RootCommand("tag")
    public static class TagCommand {

        @Execute
        public void run(
                TestCommandSource source,
                @Named("name") @Suggest({"archer", "only-name"}) String name,
                @Flag("tags") @studio.mevera.imperat.annotations.types.SuggestionProvider(TagSuggestions.class) List<String> tags
        ) {
        }
    }

    private static TestImperat annotated(Object command, ArgumentType<TestCommandSource, Kit> type) {
        TestImperat imperat = TestImperatConfig.builder().argTypes(types -> types.register(Kit.class, type)).build();
        imperat.registerCommand(command);
        return imperat;
    }

    private static TestImperat withArgument(TestImperatConfig config, SuggestionProvider<TestCommandSource> provider) {
        return overloads(config, List.of(Argument.requiredText("x")), List.of(provider));
    }

    private static TestImperat withArgument(SuggestionProvider<TestCommandSource> provider) {
        return withArgument(TestImperatConfig.builder(), provider);
    }

    /** One pathway for each provider. They are suggested in this order. */
    private static TestImperat overloads(
            SuggestionProvider<TestCommandSource> first, SuggestionProvider<TestCommandSource> second
    ) {
        return overloads(
                TestImperatConfig.builder(), List.of(Argument.requiredInt("a"), Argument.requiredText("b")), List.of(first, second));
    }

    private static TestImperat overloads(
            TestImperatConfig config,
            List<ArgumentBuilder<TestCommandSource, ?>> arguments,
            List<SuggestionProvider<TestCommandSource>> providers
    ) {
        TestImperat imperat = config.build();
        var command = Command.create(imperat, "cmd");
        for (int i = 0; i < arguments.size(); i++) {
            command.pathway(CommandPathway.<TestCommandSource>builder()
                                    .arguments(arguments.get(i).suggest(providers.get(i)).build())
                                    .execute((source, context) -> {}));
        }
        imperat.registerSimpleCommand(command.build());
        return imperat;
    }

    /** That of {@code cmd} without anything behind it. */
    private static SuggestionContext<TestCommandSource> contextOf(TestImperat imperat) {
        return imperat.config().getContextFactory().createSuggestionContext(
                imperat, SOURCE, imperat.getCommand("cmd"), "cmd", ArgumentInput.parseAutoCompletion("", true));
    }

    private static SuggestionProvider<TestCommandSource> suggesting(Suggestion... suggestions) {
        return SuggestionProvider.withTooltips((context, argument) -> Arrays.asList(suggestions));
    }

    private static List<Suggestion> complete(TestImperat imperat, String line) {
        List<Suggestion> suggestions = imperat.autoCompleteWithTooltips(SOURCE, line).join();
        assertThat(imperat.autoComplete(SOURCE, line).join()).as("the same without tooltips")
                .isEqualTo(Suggestion.toValues(suggestions));
        return suggestions;
    }

    // ---------------------------------------------------------------- where providers are used

    /** An entry is {@code value:tooltip} or only the value. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "'kit '|archer:A bow,miner:A pickaxe,plain,-with,-type",
            "'kit M'|miner:A pickaxe",
            "'kit x -with '|archer:A bow,miner:A pickaxe,plain",
            "'kit x -with p'|plain",
            "'kit x -with='|-with=archer:A bow,-with=miner:A pickaxe,-with=plain",
            "'kit x -with=mi'|-with=miner:A pickaxe",
            "'kit x -type a'|archer:A bow",
            "'kit x -type=a'|-type=archer:A bow",
    })
    void everyPlaceKeepsTheTooltip(String line, String expected) {
        TestImperat imperat = annotated(new KitCommand(), new KitArgument(new Kits()));

        assertThat(complete(imperat, line))
                .extracting(suggestion -> suggestion.hasTooltip() ? suggestion.value() + ":" + suggestion.tooltip() : suggestion.value())
                .containsExactly(expected.split(","));
    }

    @Test
    void typesThatWrapAnotherOneKeepTheTooltip() {
        for (var provider : List.of(new Kits(), new KitDatabase())) {
            assertThat(complete(annotated(new OptionalCommand(), new KitArgument(provider)), "maybe ")).containsExactly(ARCHER, MINER, PLAIN);
            assertThat(complete(annotated(new FutureCommand(), new KitArgument(provider)), "future a")).containsExactly(ARCHER);
        }
    }

    @Test
    void mappedTypesKeepTheTooltip() {
        for (var provider : List.of(new Kits(), new KitDatabase())) {
            var mapped = new KitArgument(provider).map(Kit.class, kit -> kit);
            assertThat(complete(annotated(new OptionalCommand(), mapped), "maybe m")).containsExactly(MINER);

            var joined = new KitArgument(provider).map(Kit.class, kit -> kit);
            joined.addStaticSuggestions("added");
            assertThat(complete(annotated(new OptionalCommand(), joined), "maybe "))
                    .containsExactly(ARCHER, MINER, PLAIN, Suggestion.of("added"));
            assertThat(joined.getSuggestionProvider().provideSuggestionsAsynchronously(null, null).join()).contains(ARCHER);
            assertThat(joined.getSuggestionProvider().provideAsynchronously(null, null).join()).containsExactly("archer", "miner", "plain", "added");

            var replaced = new KitArgument(new OldProvider()).map(Kit.class, kit -> kit).withSuggestions(provider);
            assertThat(complete(annotated(new OptionalCommand(), replaced), "maybe ")).containsExactly(ARCHER, MINER, PLAIN);
        }
    }

    @Test
    void theDefaultProviderOfTheConfigMayHaveTooltips() {
        TestImperat imperat = TestImperatConfig.builder().defaultSuggestionProvider(new Kits()).build();
        imperat.registerSimpleCommand(Command.create(imperat, "cmd").pathway(
                CommandPathway.<TestCommandSource>builder()
                        .arguments(Argument.requiredText("x"))
                        .execute((source, context) -> {})).build());

        assertThat(complete(imperat, "cmd a")).containsExactly(ARCHER);
    }

    @Test
    void fixedSuggestionsHaveNoTooltip() {
        assertThat(complete(annotated(new FixedCommand(), new KitArgument(new Kits())), "fixed "))
                .containsExactly(Suggestion.of("one"), Suggestion.of("two"));
    }

    // ---------------------------------------------------------------- only the value counts

    @Test
    void whatIsTypedIsNotSearchedInTooltips() {
        var fuzzy = withArgument(TestImperatConfig.builder().autoCompleterFactory(new NativeAutoCompleterFactory<>(true)), new Kits());

        assertThat(complete(withArgument(new Kits()), "cmd A")).containsExactly(ARCHER);
        assertThat(complete(withArgument(new Kits()), "cmd bow")).isEmpty();
        assertThat(complete(fuzzy, "cmd INE")).containsExactly(MINER);
        assertThat(complete(fuzzy, "cmd bow")).isEmpty();
    }

    @Test
    void aValueAppearsOnceWithTheFirstTooltipForIt() {
        var imperat = overloads(
                suggesting(Suggestion.of("same", "first"), Suggestion.of("late")),
                suggesting(Suggestion.of("same", "second"), Suggestion.of("late", "explained"), PLAIN)
        );

        assertThat(complete(imperat, "cmd "))
                .containsExactly(Suggestion.of("same", "first"), Suggestion.of("late", "explained"), PLAIN);
    }

    /** Behind {@code -tags red}, the next word is another tag or the name. Both suggest the same word. */
    @Test
    void aTooltipOfAFlagValueIsKeptForTheSameWordAsAnArgument() {
        TestImperat imperat = annotated(new TagCommand(), new KitArgument(new Kits()));

        assertThat(complete(imperat, "tag -tags red ")).containsExactly(Suggestion.of("archer", "a tag"), Suggestion.of("only-name"));
    }

    @Test
    void entriesWithoutAValueAreLeftOut() {
        assertThat(complete(withArgument(suggesting(ARCHER, null, Suggestion.of("", "nothing to accept"))), "cmd ")).containsExactly(ARCHER);

        var flag = new KitArgument(suggesting(null, MINER));
        assertThat(complete(annotated(new KitCommand(), flag), "kit x -type ")).containsExactly(MINER);
        assertThat(complete(withArgument(SuggestionProvider.withTooltips((context, argument) -> null)), "cmd ")).isEmpty();
    }

    // ---------------------------------------------------------------- the methods of a provider

    @Test
    void aProviderForTooltipsOnlyImplementsOneMethod() {
        SuggestionProvider<TestCommandSource> kits = new Kits();

        assertThat(kits.provide(null, null)).containsExactly("archer", "miner", "plain");
        assertThat(kits.provideAsynchronously(null, null).join()).containsExactly("archer", "miner", "plain");
        assertThat(kits.provideSuggestionsAsynchronously(null, null).join()).containsExactly(ARCHER, MINER, PLAIN);
        assertThat(new KitDatabase().provideAsynchronously(null, null).join()).containsExactly("archer", "miner", "plain");
    }

    @Test
    void aLambdaStillIsAProviderOfStrings() {
        SuggestionProvider<TestCommandSource> lambda = (context, argument) -> List.of("one");

        assertThat(complete(withArgument(lambda), "cmd ")).containsExactly(Suggestion.of("one"));
        assertThat(lambda.provideSuggestions(null, null)).containsExactly(Suggestion.of("one"));
        assertThat(lambda.provideSuggestionsAsynchronously(null, null).join()).containsExactly(Suggestion.of("one"));
    }

    @Test
    void anAsynchronousProviderOfStringsIsNotAskedInTheBlockingWay() {
        assertThat(complete(withArgument(new OldDatabase()), "cmd ")).containsExactly(Suggestion.of("alice"), Suggestion.of("bob"));
        assertThat(new OldDatabase().provideSuggestionsAsynchronously(null, null).join())
                .containsExactly(Suggestion.of("alice"), Suggestion.of("bob"));
    }

    @Test
    void tooltipsCanBeAddedToAnExistingProvider() {
        var extended = new OldProvider() {
            @Override
            public List<Suggestion> provideSuggestions(SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument) {
                return List.of(Suggestion.of("blocking", "explained"));
            }
        };
        var extendedDatabase = new OldDatabase() {
            @Override
            public CompletableFuture<List<Suggestion>> provideSuggestionsAsynchronously(
                    SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument
            ) {
                return super.provideSuggestionsAsynchronously(context, argument)
                               .thenApply(people -> people.stream().map(person -> Suggestion.of(person.value(), "online")).toList());
            }
        };

        assertThat(complete(withArgument(extended), "cmd ")).containsExactly(Suggestion.of("blocking", "explained"));
        assertThat(extended.provideSuggestionsAsynchronously(null, null).join()).containsExactly(Suggestion.of("blocking", "explained"));
        assertThat(complete(withArgument(extendedDatabase), "cmd a")).containsExactly(Suggestion.of("alice", "online"));
    }

    @Test
    void aProviderThatDoesNotOverrideTheAsynchronousMethodRunsWhereTheTreeIsWalked() {
        AtomicReference<Thread> askedOn = new AtomicReference<>();
        var imperat = withArgument(SuggestionProvider.withTooltips((context, argument) -> {
            askedOn.set(Thread.currentThread());
            return List.of(ARCHER);
        }));
        Command<TestCommandSource> command = imperat.getCommand("cmd");
        var context = contextOf(imperat);

        assertThat(command.tree().tabCompleteWithTooltips(context, argument -> true)).isCompletedWithValue(List.of(ARCHER));
        assertThat(askedOn).hasValue(Thread.currentThread());
        assertThat(command.tree().tabCompleteWithTooltips(context, argument -> false)).isCompletedWithValue(List.of());
    }

    @Test
    void theInheritedMethodsUseTheSuggestionExecutor() {
        List<Runnable> tasks = new ArrayList<>();
        var imperat = withArgument(TestImperatConfig.builder().suggestionExecutor(tasks::add), new Kits());
        var context = contextOf(imperat);
        SuggestionProvider<TestCommandSource> lambda = (ignored, argument) -> List.of("one");

        var withTooltips = new Kits().provideSuggestionsAsynchronously(context, null);
        var strings = new Kits().provideAsynchronously(context, null);
        var ofLambda = lambda.provideSuggestionsAsynchronously(context, null);
        var completed = imperat.autoCompleteWithTooltips(SOURCE, "cmd m");

        assertThat(tasks).hasSize(4);
        assertThat(withTooltips).isNotDone();
        tasks.forEach(Runnable::run);
        assertThat(withTooltips).isCompletedWithValue(List.of(ARCHER, MINER, PLAIN));
        assertThat(strings).isCompletedWithValue(List.of("archer", "miner", "plain"));
        assertThat(ofLambda).isCompletedWithValue(List.of(Suggestion.of("one")));
        assertThat(completed).isCompletedWithValue(List.of(MINER));
    }

    @Test
    void aFailureIsReportedOnceAndNothingIsSuggested() {
        AtomicReference<Throwable> reported = new AtomicReference<>();
        var failure = new IllegalStateException("no connection");
        for (SuggestionProvider<TestCommandSource> provider : List.<SuggestionProvider<TestCommandSource>>of(
                SuggestionProvider.withTooltips((context, argument) -> {
                    throw failure;
                }),
                new TooltipSuggestionProvider<>() {
                    @Override
                    public List<Suggestion> provideSuggestions(
                            SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument) {
                        return List.of();
                    }

                    @Override
                    public CompletableFuture<List<Suggestion>> provideSuggestionsAsynchronously(
                            SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument) {
                        return CompletableFuture.failedFuture(failure);
                    }
                }
        )) {
            var imperat = withArgument(provider);
            imperat.config().setErrorHandler(IllegalStateException.class, (error, context) -> assertThat(reported.getAndSet(error)).isNull());

            assertThat(imperat.autoCompleteWithTooltips(SOURCE, "cmd ").join()).isEmpty();
            assertThat(reported.getAndSet(null)).isSameAs(failure);
        }
    }

    // ---------------------------------------------------------------- completers of plugins

    @Test
    void aCompleterThatOnlyKnowsStringsWorksAsBefore() {
        var imperat = withArgument(TestImperatConfig.builder().autoCompleterFactory(command -> new AutoCompleter<>(command) {
            @Override
            public CompletableFuture<List<String>> autoComplete(SuggestionContext<TestCommandSource> context) {
                return CompletableFuture.completedFuture(List.of("custom"));
            }
        }), new Kits());

        assertThat(complete(imperat, "cmd ")).containsExactly(Suggestion.of("custom"));
    }

    @Test
    void unknownCommandsHaveNoSuggestions() {
        assertThat(complete(withArgument(new Kits()), "other ")).isEmpty();
        assertThat(complete(withArgument(new Kits()), "cmd")).isEmpty();
    }

    // ---------------------------------------------------------------- the type itself

    @Test
    void anEmptyTooltipIsNone() {
        assertThat(Suggestion.of("a", "")).isEqualTo(Suggestion.of("a")).isEqualTo(Suggestion.of("a", null));
        assertThat(Suggestion.of("a", "").hasTooltip()).isFalse();
        assertThat(ARCHER.withValue("b")).isEqualTo(Suggestion.of("b", "A bow"));
        assertThatNullPointerException().isThrownBy(() -> Suggestion.of(null));
    }
}
