package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.command.suggestions.NativeAutoCompleterFactory;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.providers.SuggestionProvider;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

/** Every change of threads that Imperat makes to compute suggestions goes through the executor of the config. */
@Timeout(20)
class SuggestionExecutorTest {

    private static final TestCommandSource SOURCE = new TestCommandSource(System.out);

    private final List<Throwable> printed = new CopyOnWriteArrayList<>();
    private final List<Thread> askedOn = new CopyOnWriteArrayList<>();
    private final SuggestionProvider<TestCommandSource> names = (context, argument) -> {
        askedOn.add(Thread.currentThread());
        return List.of("alice", "bob");
    };

    /** An executor that remembers how many tasks it got. */
    private static final class Counting implements Executor {

        private final Executor delegate;
        private final AtomicInteger tasks = new AtomicInteger();

        private Counting(Executor delegate) {
            this.delegate = delegate;
        }

        @Override
        public void execute(@NotNull Runnable task) {
            tasks.incrementAndGet();
            delegate.execute(task);
        }
    }

    private TestImperatConfig builder(boolean fuzzy) {
        return TestImperatConfig.builder()
                       .throwablePrinter(printed::add)
                       .autoCompleterFactory(new NativeAutoCompleterFactory<>(fuzzy));
    }

    private static TestImperat withCommand(TestImperatConfig config, SuggestionProvider<TestCommandSource> provider) {
        TestImperat imperat = config.build();
        imperat.registerSimpleCommand(Command.create(imperat, "cmd").pathway(
                CommandPathway.<TestCommandSource>builder()
                        .arguments(Argument.<TestCommandSource>requiredText("name").suggest(provider).build())
                        .execute((source, context) -> {})).build());
        return imperat;
    }

    private static SuggestionContext<TestCommandSource> contextOf(TestImperat imperat) {
        return imperat.config().getContextFactory().createSuggestionContext(
                imperat, SOURCE, imperat.getCommand("cmd"), "cmd", ArgumentInput.parseAutoCompletion("", true)
        );
    }

    private static ExecutorService shutDownExecutor() {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.shutdown();
        return executor;
    }

    @Test
    void theDefaultIsTheExecutorOfCompletableFuture() {
        TestImperat imperat = withCommand(builder(false), names);

        assertThat(imperat.config().getSuggestionExecutor()).isSameAs(new CompletableFuture<>().defaultExecutor());
        assertThat(imperat.autoComplete(SOURCE, "cmd ").join()).containsExactly("alice", "bob");
        assertThat(names.provideAsynchronously(contextOf(imperat), null).join()).containsExactly("alice", "bob");
        assertThat(askedOn).hasSize(2).doesNotContain(Thread.currentThread());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void theCallingThreadCanComputeThem(boolean fuzzy) {
        TestImperat imperat = withCommand(builder(fuzzy).suggestionExecutor(Runnable::run), names);

        var suggestions = imperat.autoComplete(SOURCE, "cmd b");

        assertThat(suggestions).isCompletedWithValue(List.of("bob"));
        assertThat(askedOn).containsExactly(Thread.currentThread());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void anExecutorGetsOneTaskForEachCompletion(boolean fuzzy) {
        ExecutorService threads = Executors.newSingleThreadExecutor(task -> new Thread(task, "suggestions"));
        try {
            Counting executor = new Counting(threads);
            TestImperat imperat = withCommand(builder(fuzzy).execution(execution -> execution.suggestionExecutor(executor)), names);

            assertThat(imperat.autoComplete(SOURCE, "cmd ").join()).containsExactly("alice", "bob");
            assertThat(executor.tasks).hasValue(1);
            assertThat(askedOn).extracting(Thread::getName).containsExactly("suggestions");
        } finally {
            threads.shutdownNow();
        }
    }

    @Test
    void aProviderThatIsAskedAsynchronouslyUsesIt() {
        Counting executor = new Counting(Runnable::run);
        TestImperat imperat = withCommand(builder(false).suggestionExecutor(executor), names);

        assertThat(names.provideAsynchronously(contextOf(imperat), null)).isCompletedWithValue(List.of("alice", "bob"));
        assertThat(executor.tasks).hasValue(1);
        assertThat(askedOn).containsExactly(Thread.currentThread());
    }

    private static final class Name extends SimpleArgumentType<TestCommandSource, String> {

        private final SuggestionProvider<TestCommandSource> provider;

        private Name(SuggestionProvider<TestCommandSource> provider) {
            super(String.class);
            this.provider = provider;
        }

        @Override
        public String parse(
                @NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument, @NotNull String input
        ) {
            return input;
        }

        @Override
        public SuggestionProvider<TestCommandSource> getSuggestionProvider() {
            return provider;
        }
    }

    /** It asks two providers, each in the way its caller wants. */
    @Test
    void theProvidersBehindAMappedTypeUseIt() {
        Counting executor = new Counting(Runnable::run);
        TestImperat imperat = withCommand(builder(false).suggestionExecutor(executor), names);
        ArgumentType<TestCommandSource, StringBuilder> mapped = new Name(names).map(StringBuilder.class, StringBuilder::new);
        mapped.addStaticSuggestions("everyone");

        assertThat(mapped.getSuggestionProvider().provideAsynchronously(contextOf(imperat), null))
                .isCompletedWithValue(List.of("alice", "bob", "everyone"));
        assertThat(executor.tasks).hasValue(2);
    }

    @Test
    void aProviderThatAnswersLaterIsNotWaitedFor() {
        CompletableFuture<List<String>> answer = new CompletableFuture<>();
        TestImperat imperat = withCommand(builder(false).suggestionExecutor(Runnable::run), new SuggestionProvider<>() {
            @Override
            public List<String> provide(SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument) {
                throw new AssertionError("the asynchronous method is overridden");
            }

            @Override
            public CompletableFuture<List<String>> provideAsynchronously(
                    SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> parameter
            ) {
                return answer;
            }
        });

        var suggestions = imperat.autoComplete(SOURCE, "cmd ");

        assertThat(suggestions).isNotDone();
        answer.complete(List.of("late"));
        assertThat(suggestions).isCompletedWithValue(List.of("late"));
    }

    @Test
    void aNewExecutorAppliesToCommandsThatAlreadyExist() {
        TestImperat imperat = withCommand(builder(false).suggestionExecutor(shutDownExecutor()), names);

        imperat.config().setSuggestionExecutor(Runnable::run);

        assertThat(imperat.autoComplete(SOURCE, "cmd ")).isCompletedWithValue(List.of("alice", "bob"));
    }

    @Test
    void anExecutorIsRequired() {
        ImperatConfig<TestCommandSource> config = builder(false).suggestionExecutor(Runnable::run).build().config();
        Executor executor = config.getSuggestionExecutor();

        assertThatThrownBy(() -> config.setSuggestionExecutor(null)).isInstanceOf(NullPointerException.class);
        assertThat(config.getSuggestionExecutor()).isSameAs(executor);
    }

    @Test
    void aFailureOnTheCallingThreadIsHandledLikeBefore() {
        IllegalStateException failure = new IllegalStateException("broken");
        TestImperat imperat = withCommand(builder(false).suggestionExecutor(Runnable::run), (context, argument) -> {
            throw failure;
        });

        assertThat(imperat.autoComplete(SOURCE, "cmd ")).isCompletedWithValue(List.of());
        assertThat(printed).singleElement().satisfies(error -> assertThat(error).hasRootCause(failure));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aRejectedTaskSuggestsNothingAndIsReportedOnce(boolean fuzzy) {
        TestImperat imperat = withCommand(builder(fuzzy).suggestionExecutor(shutDownExecutor()), names);

        assertThat(imperat.autoComplete(SOURCE, "cmd ")).isCompletedWithValue(List.of());
        assertThat(printed).singleElement().satisfies(SuggestionExecutorTest::isRejection);

        // The other entry point, for a command that is already known.
        printed.clear();
        assertThat(imperat.getCommand("cmd").autoCompleter().autoComplete(imperat, SOURCE, "cmd", new String[]{"a"}))
                .isCompletedWithValue(List.of());
        assertThat(printed).singleElement().satisfies(SuggestionExecutorTest::isRejection);
        assertThat(askedOn).isEmpty();
    }

    private static void isRejection(Throwable error) {
        assertThat(error instanceof RejectedExecutionException ? error : error.getCause()).isInstanceOf(RejectedExecutionException.class);
    }

    @Test
    void aRejectedTaskGoesToItsErrorHandler() {
        List<Throwable> handled = new ArrayList<>();
        TestImperat imperat = withCommand(
                builder(false).suggestionExecutor(shutDownExecutor())
                        .exceptionHandler(RejectedExecutionException.class, (error, context) -> handled.add(error)),
                names
        );

        assertThat(imperat.autoComplete(SOURCE, "cmd ")).isCompletedWithValue(List.of());
        assertThat(handled).hasSize(1);
        assertThat(printed).isEmpty();
    }

    /** Bukkit's scheduler throws an exception of its own when the plugin is disabled. */
    @Test
    void anyExceptionOfTheExecutorCountsAsRejection() {
        IllegalStateException disabled = new IllegalStateException("plugin is disabled");
        TestImperat imperat = withCommand(builder(false).suggestionExecutor(task -> {
            throw disabled;
        }), names);

        assertThat(imperat.autoComplete(SOURCE, "cmd ")).isCompletedWithValue(List.of());
        assertThat(printed).singleElement().satisfies(error -> assertThat(error == disabled ? error : error.getCause()).isSameAs(disabled));
    }

    /** A caller that only looks at the future would otherwise get the exception on its own thread. */
    @Test
    void aProviderAnswersARejectedTaskWithAFailedFuture() {
        TestImperat imperat = withCommand(builder(false).suggestionExecutor(shutDownExecutor()), names);

        assertThat(names.provideAsynchronously(contextOf(imperat), null)).isCompletedExceptionally();
    }
}
