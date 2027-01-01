package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.ArgumentBuilder;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.arguments.FlagArgumentBuilder;
import studio.mevera.imperat.command.arguments.type.ArgumentTypes;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.command.suggestions.NativeAutoCompleterFactory;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.permissions.PermissionsData;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * Completion honours {@code provideAsynchronously} wherever it asks a provider, does not wait for the answer on a
 * thread, and treats every other provider as before.
 */
@Timeout(20)
class AsyncSuggestionsTest {

    private static final TestCommandSource SOURCE = new TestCommandSource(System.out);

    /** Answers when the test says so. {@code provide} must not be asked. */
    private static final class Pending implements studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource> {

        private final CompletableFuture<List<String>> answer = new CompletableFuture<>();
        private final CountDownLatch asked = new CountDownLatch(1);
        private volatile Thread askedOn;

        @Override
        public List<String> provide(SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument) {
            throw new AssertionError("the asynchronous method is overridden");
        }

        @Override
        public CompletableFuture<List<String>> provideAsynchronously(
                SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> parameter
        ) {
            askedOn = Thread.currentThread();
            asked.countDown();
            return answer;
        }

        /** Until the thread that asked has nothing to do with the completion any more. */
        void awaitReleasedThread() throws InterruptedException {
            asked.await();
            while (Arrays.stream(askedOn.getStackTrace()).anyMatch(frame -> frame.getClassName().startsWith("studio.mevera"))) {
                Thread.sleep(5);
            }
        }
    }

    /** Overrides only the asynchronous method in a useful way, like a provider that queries a database. */
    public static class Database implements studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument) {
            return List.of("blocking");
        }

        @Override
        public CompletableFuture<List<String>> provideAsynchronously(
                SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> parameter
        ) {
            return CompletableFuture.supplyAsync(() -> List.of("alice", "bob"));
        }
    }

    public static final class InheritedDatabase extends Database {

    }

    record Account(String name) {

    }

    private static final class AccountArgument extends SimpleArgumentType<TestCommandSource, Account> {

        @Override
        public Account parse(
                @NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument, @NotNull String input
        ) {
            return new Account(input);
        }

        @Override
        public studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource> getSuggestionProvider() {
            return new Database();
        }
    }

    @RootCommand("bank")
    public static class BankCommand {

        @Execute
        public void run(TestCommandSource source, @Named("holder") @SuggestionProvider(Database.class) String holder,
                @Flag({"to", "t"}) @SuggestionProvider(InheritedDatabase.class) String to,
                @Flag("account") Account account) {
        }
    }

    @RootCommand("maybe")
    public static class OptionalCommand {

        @Execute
        public void run(TestCommandSource source, @Named("account") Optional<Account> account) {
        }
    }

    @RootCommand("future")
    public static class FutureCommand {

        @Execute
        public void run(TestCommandSource source, @Named("account") CompletableFuture<Account> account) {
        }
    }

    private static TestImperat annotated(Object command) {
        return annotated(command, TestImperatConfig.builder());
    }

    private static TestImperat annotated(Object command, TestImperatConfig config) {
        TestImperat imperat = config.argTypes(types -> types.register(Account.class, new AccountArgument())).build();
        imperat.registerCommand(command);
        return imperat;
    }

    /**
     * The command {@code cmd} with one pathway for each provider: {@code <a>}, {@code <b>} and {@code <c>}, which
     * differ in their types and are suggested in this order.
     */
    @SafeVarargs
    private static TestImperat overloads(studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource>... providers) {
        return overloads(TestImperatConfig.builder(), providers);
    }

    @SafeVarargs
    private static TestImperat overloads(
            TestImperatConfig config, studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource>... providers
    ) {
        List<ArgumentBuilder<TestCommandSource, ?>> arguments =
                List.of(Argument.requiredDouble("a"), Argument.requiredInt("b"), Argument.requiredText("c"));
        TestImperat imperat = config.build();
        var command = Command.create(imperat, "cmd");
        for (int i = 0; i < providers.length; i++) {
            command.pathway(CommandPathway.<TestCommandSource>builder()
                                    .arguments(arguments.get(i).suggest(providers[i]).build())
                                    .execute((source, context) -> {}));
        }
        imperat.registerSimpleCommand(command.build());
        return imperat;
    }

    private static List<String> complete(TestImperat imperat, String line) {
        return imperat.autoComplete(SOURCE, line).join();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "'bank '|alice,bob,-to,-t,-account",
            "'bank b'|bob",
            "'bank x -to '|alice,bob",
            "'bank x -t A'|alice",
            "'bank x -to='|-to=alice,-to=bob",
            "'bank x -t=b'|-t=bob",
            "'bank x -account '|alice,bob",
            "'bank x -account=a'|-account=alice",
    })
    void everyPlaceAsksTheAsynchronousMethod(String line, String expected) {
        assertThat(complete(annotated(new BankCommand()), line)).containsExactly(expected.split(","));
    }

    @Test
    void typesThatWrapAnotherOneAskItsAsynchronousMethod() {
        assertThat(complete(annotated(new OptionalCommand()), "maybe ")).containsExactly("alice", "bob");
        assertThat(complete(annotated(new FutureCommand()), "future b")).containsExactly("bob");
    }

    @Test
    void theDefaultProviderOfTheConfigIsAskedAsynchronously() {
        TestImperat imperat = TestImperatConfig.builder().defaultSuggestionProvider(new Database()).build();
        imperat.registerSimpleCommand(Command.create(imperat, "cmd").pathway(
                CommandPathway.<TestCommandSource>builder()
                        .arguments(Argument.requiredText("x"))
                        .execute((source, context) -> {})).build());

        assertThat(complete(imperat, "cmd ")).containsExactly("alice", "bob");
    }

    @Test
    void theFuzzyCompleterAsksTheAsynchronousMethod() {
        TestImperat imperat = annotated(
                new BankCommand(), TestImperatConfig.builder().autoCompleterFactory(new NativeAutoCompleterFactory<>(true))
        );

        assertThat(complete(imperat, "bank LIC")).containsExactly("alice");
        assertThat(complete(imperat, "bank x -to OB")).containsExactly("bob");
    }

    @ParameterizedTest
    @ValueSource(strings = {"cmd ", "cmd x -to ", "cmd x -to="})
    void noThreadWaitsForTheAnswer(String line) throws InterruptedException {
        Pending pending = new Pending();
        TestImperat imperat = TestImperatConfig.builder().build();
        imperat.registerSimpleCommand(Command.create(imperat, "cmd").pathway(
                CommandPathway.<TestCommandSource>builder().arguments(
                        Argument.<TestCommandSource>requiredText("x").suggest(pending).build(),
                        FlagArgumentBuilder.ofFlag("to", ArgumentTypes.<TestCommandSource>string()).suggestForInputValue(pending).build()
                ).execute((source, context) -> {})).build());

        var result = imperat.autoComplete(SOURCE, line);

        pending.awaitReleasedThread();
        assertThat(result).isNotDone();
        pending.answer.complete(List.of("late"));
        assertThat(result.join()).contains(line.endsWith("=") ? "-to=late" : "late");
    }

    @Test
    void theOrderIsThatOfTheArgumentsAndNotOfTheAnswers() throws InterruptedException {
        Pending first = new Pending();
        Pending second = new Pending();
        TestImperat imperat = overloads(
                first, (context, argument) -> List.of("now", "shared"), second
        );

        var result = imperat.autoComplete(SOURCE, "cmd ");
        // Both are asked before either of them has answered.
        first.asked.await();
        second.asked.await();
        second.answer.complete(List.of("shared", "two"));
        first.answer.complete(Arrays.asList("one", null, "", "shared"));

        assertThat(result.join()).containsExactly("one", "shared", "now", "two");
    }

    @Test
    void severalOptionalArgumentsKeepTheirOrder() {
        Pending pending = new Pending();
        pending.answer.complete(List.of("one", "same"));
        TestImperat imperat = TestImperatConfig.builder().overlapOptionalParameterSuggestions(true).build();
        imperat.registerSimpleCommand(Command.create(imperat, "cmd").pathway(
                CommandPathway.<TestCommandSource>builder().arguments(
                        Argument.<TestCommandSource>optionalInt("a").suggest(pending).build(),
                        Argument.<TestCommandSource>optionalText("b").suggest((context, argument) -> List.of("same", "two")).build()
                ).execute((source, context) -> {})).build());

        assertThat(complete(imperat, "cmd ")).containsExactly("one", "same", "same", "two");
    }

    @Test
    void aProviderWithoutTheOverrideRunsOnTheThreadThatWalksTheTree() {
        List<Thread> threads = Collections.synchronizedList(new ArrayList<>());
        Pending pending = new Pending();
        TestImperat imperat = overloads(
                (context, argument) -> {
                    threads.add(Thread.currentThread());
                    return List.of("a");
                },
                pending,
                (context, argument) -> {
                    threads.add(Thread.currentThread());
                    return List.of("c");
                }
        );

        var result = imperat.autoComplete(SOURCE, "cmd ");
        pending.answer.completeAsync(() -> List.of("b"));

        assertThat(result.join()).containsExactly("a", "b", "c");
        assertThat(threads).hasSize(2).containsOnly(pending.askedOn);
    }

    /** A list is read as soon as the provider returns it, because it may be the provider's own. */
    @Test
    void aProviderMayReuseItsList() {
        Pending pending = new Pending();
        List<String> own = new ArrayList<>();
        studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource> reusing = (context, argument) -> {
            own.clear();
            own.add(argument.getName());
            return own;
        };
        TestImperat imperat = overloads(reusing, pending, reusing);

        var result = imperat.autoComplete(SOURCE, "cmd ");
        pending.answer.completeAsync(() -> {
            own.clear();
            return List.of("b");
        });

        assertThat(result.join()).containsExactly("a", "b", "c");
    }

    @Test
    void nullAnswersSuggestNothing() {
        Pending nullList = new Pending();
        nullList.answer.complete(null);
        TestImperat imperat = overloads(
                nullList, answering(() -> null), (context, argument) -> List.of("c")
        );

        assertThat(complete(imperat, "cmd ")).containsExactly("c");
    }

    /** Everything that decides about suggestions: overloads, subcommands, optional and greedy arguments, and flags. */
    private static TestImperat commandWith(
            UnaryOperator<studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource>> kind
    ) {
        TestImperat imperat = TestImperatConfig.builder().overlapOptionalParameterSuggestions(true).build();
        Function<String, studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource>> provider = name ->
                kind.apply((context, argument) -> Arrays.asList(name + "1", "shared", null, "", name + "2", name + "1"));
        imperat.registerSimpleCommand(
                Command.create(imperat, "cmd")
                        .pathway(CommandPathway.<TestCommandSource>builder().arguments(
                                Argument.<TestCommandSource>requiredInt("number").suggest(provider.apply("number")).build(),
                                Argument.<TestCommandSource>optionalInt("first").suggest(provider.apply("first")).build(),
                                Argument.<TestCommandSource>optionalText("second").suggest(provider.apply("second")).build(),
                                FlagArgumentBuilder.ofFlag("to", ArgumentTypes.<TestCommandSource>string()).aliases("t")
                                        .suggestForInputValue(provider.apply("to")).build(),
                                FlagArgumentBuilder.<TestCommandSource, Object>ofSwitch("silent").build()
                        ).execute((source, context) -> {}))
                        .pathway(CommandPathway.<TestCommandSource>builder().arguments(
                                Argument.<TestCommandSource>requiredText("text").suggest(provider.apply("text")).build()
                        ).execute((source, context) -> {}))
                        .subCommand(Command.create(imperat, "say").pathway(CommandPathway.<TestCommandSource>builder().arguments(
                                Argument.<TestCommandSource>requiredGreedy("message").suggest(provider.apply("message")).build()
                        ).execute((source, context) -> {})).build())
                        .build());
        return imperat;
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "cmd", "cmd ", "cmd s", "cmd SH", "cmd nope", "cmd 1 ", "cmd 1 f", "cmd 1 2 ", "cmd 1 2 x ", "cmd 1 -", "cmd 1 -to ",
            "cmd 1 -to SH", "cmd 1 -to=", "cmd 1 -t=to1", "cmd 1 -unknown=", "cmd 1 -silent=", "cmd 1 -silent ", "cmd 1 -to x ",
            "cmd 1 -to x -", "cmd text ", "cmd say ", "cmd say m", "cmd say hello ", "cmd say hello sh", "cmd  ", "unknown "
    })
    void theAnswersAreCombinedLikeThoseOfSynchronousProviders(String line) {
        List<String> synchronous = complete(commandWith(provider -> provider), line);

        assertThat(complete(commandWith(AsyncSuggestionsTest::delayed), line)).isEqualTo(synchronous);
        AtomicBoolean delay = new AtomicBoolean();
        assertThat(complete(commandWith(provider -> delay.getAndSet(!delay.get()) ? delayed(provider) : provider), line))
                .isEqualTo(synchronous);
    }

    private static Database delayed(studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource> provider) {
        return new Database() {
            @Override
            public CompletableFuture<List<String>> provideAsynchronously(
                    SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> parameter
            ) {
                return CompletableFuture.supplyAsync(
                        () -> provider.provide(context, parameter), CompletableFuture.delayedExecutor(5, TimeUnit.MILLISECONDS)
                );
            }
        };
    }

    private static SuggestionContext<TestCommandSource> contextOf(TestImperat imperat, String command, String arguments) {
        return contextOf(imperat, command, arguments, arguments.isEmpty());
    }

    private static SuggestionContext<TestCommandSource> contextOf(
            TestImperat imperat, String command, String arguments, boolean endsWithSpace
    ) {
        return imperat.config().getContextFactory().createSuggestionContext(
                imperat, SOURCE, imperat.getCommand(command), command, ArgumentInput.parseAutoCompletion(arguments, endsWithSpace)
        );
    }

    @Test
    void theTreeNeedsNoOtherThreadForSynchronousProviders() {
        List<Thread> threads = new ArrayList<>();
        TestImperat imperat = overloads((context, argument) -> {
            threads.add(Thread.currentThread());
            return List.of("Alice", "Bob");
        });
        var tree = imperat.getCommand("cmd").tree();

        assertThat(tree.tabCompleteAsync(contextOf(imperat, "cmd", "a"))).isCompletedWithValue(List.of("Alice"));
        assertThat(tree.tabCompleteRawAsync(contextOf(imperat, "cmd", "a"))).isCompletedWithValue(List.of("Alice", "Bob"));
        assertThat(threads).hasSize(2).containsOnly(Thread.currentThread());
    }

    /** Everything but the names and values of flags can be left out, and is not asked about then. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "none", value = {
            "''|number|number1,shared,number2,-to,-t,-silent",
            "''|say|say,-to,-t,-silent",
            "''|nothing|-to,-t,-silent",
            "'1 '|first,second|first1,shared,first2,first1,second1,shared,second2,second1,-to,-t,-silent",
            "'1 '|second|second1,shared,second2,second1,-to,-t,-silent",
            "'1 '|nothing|-to,-t,-silent",
            "'1 -s'|nothing|-silent",
            "'1 -silent '|nothing|-to,-t",
            "'1 -to '|nothing|to1,shared,to2,to1",
            "'1 -to=s'|nothing|-to=shared",
            "'say '|message|message1,shared,message2",
            "'say '|nothing|none",
    })
    void argumentsCanBeLeftOut(String arguments, String included, String expected) {
        List<String> names = List.of(included.split(","));
        Set<String> asked = new HashSet<>();
        TestImperat imperat = commandWith(provider -> (context, argument) -> {
            asked.add(argument.getName());
            return provider.provide(context, argument);
        });
        var context = contextOf(imperat, "cmd", arguments.stripTrailing(), arguments.isEmpty() || arguments.endsWith(" "));

        var result = imperat.getCommand("cmd").tree().tabCompleteAsync(context, argument -> names.contains(argument.getName()));

        assertThat(result.join().stream().filter(suggestion -> suggestion != null && !suggestion.isEmpty()))
                .containsExactlyElementsOf(expected == null ? List.of() : List.of(expected.split(",")));
        asked.remove("to");
        assertThat(names).containsAll(asked);
    }

    /** The command {@code cmd} with one argument, whose type adds "added" to what {@code original} suggests. */
    private static TestImperat joined(studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource> original) {
        var type = ArgumentTypes.<TestCommandSource>string().map(Account.class, Account::new).withSuggestions(original);
        type.addStaticSuggestions("added");
        TestImperat imperat = TestImperatConfig.builder().build();
        imperat.registerSimpleCommand(Command.create(imperat, "cmd").pathway(
                CommandPathway.<TestCommandSource>builder()
                        .arguments(Argument.required("account", type).build())
                        .execute((source, context) -> {})).build());
        return imperat;
    }

    @Test
    void joinedSynchronousProvidersNeedNoOtherThreadEither() {
        List<Thread> threads = Collections.synchronizedList(new ArrayList<>());
        TestImperat imperat = joined((context, argument) -> {
            threads.add(Thread.currentThread());
            return List.of("alice");
        });

        assertThat(imperat.getCommand("cmd").tree().tabCompleteAsync(contextOf(imperat, "cmd", "")))
                .isCompletedWithValue(List.of("alice", "added"));
        assertThat(threads).containsExactly(Thread.currentThread());
    }

    @Test
    void aJoinedAsynchronousProviderIsNotAwaited() {
        Pending pending = new Pending();
        TestImperat imperat = joined(pending);

        var result = imperat.getCommand("cmd").tree().tabCompleteAsync(contextOf(imperat, "cmd", ""));

        assertThat(result).isNotDone();
        pending.answer.complete(null);
        assertThat(result.join()).containsExactly("added");
    }

    @Test
    void theBlockingMethodsOfTheTreeWaitForTheAnswer() {
        TestImperat imperat = overloads(delayed((context, argument) -> List.of("Alice", "Bob")));
        var tree = imperat.getCommand("cmd").tree();

        assertThat(tree.tabComplete(contextOf(imperat, "cmd", "a"))).containsExactly("Alice");
        assertThat(tree.tabCompleteRaw(contextOf(imperat, "cmd", "a"))).containsExactly("Alice", "Bob");
    }

    @Test
    void theProviderOfAFlagForwardsToThatOfItsValue() {
        FlagArgument<TestCommandSource> to = FlagArgumentBuilder.ofFlag("to", ArgumentTypes.<TestCommandSource>string())
                                                     .suggestForInputValue(new Database()).build();
        TestImperat imperat = TestImperatConfig.builder().build();
        imperat.registerSimpleCommand(Command.create(imperat, "cmd").pathway(
                CommandPathway.<TestCommandSource>builder().arguments(to).execute((source, context) -> {})).build());
        var provider = imperat.config().getParameterSuggestionResolver(to);

        assertThat(provider.provideAsynchronously(contextOf(imperat, "cmd", "-to a"), to).join()).containsExactly("alice", "bob");
        assertThat(provider.provide(contextOf(imperat, "cmd", "-to a"), to)).containsExactly("blocking");
        assertThat(provider.provideAsynchronously(contextOf(imperat, "cmd", "-"), to).join()).containsExactly("-to");
    }

    private static final RuntimeException BROKEN = new IllegalStateException("broken provider");

    private static Database answering(Supplier<CompletableFuture<List<String>>> answer) {
        return new Database() {
            @Override
            public CompletableFuture<List<String>> provideAsynchronously(
                    SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> parameter
            ) {
                return answer.get();
            }
        };
    }

    static Stream<studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource>> brokenProviders() {
        return Stream.of(
                // What the others have to be like.
                (context, argument) -> {
                    throw BROKEN;
                },
                answering(() -> {
                    throw BROKEN;
                }),
                answering(() -> CompletableFuture.failedFuture(BROKEN)),
                answering(() -> CompletableFuture.supplyAsync(() -> {
                    throw BROKEN;
                }))
        );
    }

    @ParameterizedTest
    @MethodSource("brokenProviders")
    void aFailureIsHandledLikeThatOfASynchronousProvider(studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource> broken) {
        List<Throwable> handledByConfig = new ArrayList<>();
        List<Throwable> handledByCommand = new ArrayList<>();
        TestImperat imperat = overloads(
                TestImperatConfig.builder().exceptionHandler(IllegalStateException.class, (error, context) -> handledByConfig.add(error)),
                (context, argument) -> List.of("a"), broken
        );

        assertThat(complete(imperat, "cmd ")).isEmpty();
        assertThat(handledByConfig).containsExactly(BROKEN);

        imperat.getCommand("cmd").setErrorHandler(CompletionException.class, (error, context) -> handledByCommand.add(error));
        assertThat(complete(imperat, "cmd ")).isEmpty();
        assertThat(handledByCommand).singleElement().extracting(Throwable::getCause).isSameAs(BROKEN);
    }

    @Test
    void aDeniedSourceDoesNotReachTheProvider() {
        Pending pending = new Pending();
        TestImperat imperat = TestImperatConfig.builder().permissionChecker(TestCommandSource::hasPermission).build();
        imperat.registerSimpleCommand(Command.create(imperat, "cmd").pathway(
                CommandPathway.<TestCommandSource>builder().arguments(
                        Argument.<TestCommandSource>requiredText("x").suggest(pending).permission(PermissionsData.of("x")).build(),
                        FlagArgumentBuilder.ofFlag("to", ArgumentTypes.<TestCommandSource>string())
                                .suggestForInputValue(pending).permission(PermissionsData.of("to")).build()
                ).execute((source, context) -> {})).build());

        for (String line : List.of("cmd ", "cmd x -to ", "cmd x -to=")) {
            assertThat(complete(imperat, line)).isEmpty();
        }
        assertThat(pending.asked.getCount()).isEqualTo(1);
    }

    /** Names a type that is missing at runtime, like the class of a plugin that is not installed. */
    public static final class MissingType {

    }

    public static final class UsesMissingType implements studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument) {
            return List.of("still here");
        }

        public void unrelated(MissingType missing) {
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void aProviderThatCannotBeInspectedIsAskedAsBefore() throws Exception {
        ClassLoader withoutTheType = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.equals(MissingType.class.getName())) {
                    throw new ClassNotFoundException(name);
                }
                if (!name.equals(UsesMissingType.class.getName())) {
                    return super.loadClass(name, resolve);
                }
                Class<?> loaded = findLoadedClass(name);
                if (loaded != null) {
                    return loaded;
                }
                try (InputStream file = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                    byte[] bytes = file.readAllBytes();
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (IOException e) {
                    throw new ClassNotFoundException(name, e);
                }
            }
        };
        var type = withoutTheType.loadClass(UsesMissingType.class.getName());
        assertThatThrownBy(type::getMethods).isInstanceOf(NoClassDefFoundError.class);
        var provider = (studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource>)
                               type.getConstructor().newInstance();

        assertThat(complete(overloads(provider), "cmd ")).containsExactly("still here");
    }
}
