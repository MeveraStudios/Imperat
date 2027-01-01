package studio.mevera.imperat.tests.responses;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.tree.help.CommandHelp;
import studio.mevera.imperat.command.tree.help.HelpQuery;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.exception.PermissionDeniedException;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.placeholders.PlaceholderDataProvider;
import studio.mevera.imperat.responses.Response;
import studio.mevera.imperat.responses.ResponseContentFetcher;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;
import studio.mevera.imperat.util.TypeWrap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

/** Texts that depend on who receives them: for one key, or for all of them. */
final class ContextualResponseTest {

    private static final ResponseKey CLOSED = () -> "shop.closed";
    private static final Map<String, String> GERMAN = Map.ofEntries(
            Map.entry("args.parsing.invalid-number-format", "'%input%' ist keine Zahl"),
            Map.entry("command.invalid-syntax", "Falsch: %invalid_usage%"),
            Map.entry("command.closest-usage", "Richtig: %closest_usage%"),
            Map.entry("command.permission-denied", "Verboten: %usage% (%denied_by%)"),
            Map.entry("command.unhandled-exception", "Interner Fehler"),
            Map.entry("flag.duplicate", "Doppelt: %flag%"),
            Map.entry("help.header", "Hilfe zu %label%"),
            Map.entry("help.footer", "%count% Einträge"),
            Map.entry("shop.closed", "Geschlossen")
    );

    private final Customer ann = new Customer(Locale.ENGLISH);
    private final Customer jan = new Customer(Locale.GERMAN);
    private final List<Throwable> printed = Collections.synchronizedList(new ArrayList<>());

    // ---------------------------------------------------------------- one key

    @Test
    void eachSourceGetsItsOwnLanguage() {
        var imperat = shop(config().contextualResponse(ResponseKey.INVALID_NUMBER_FORMAT,
                context -> isGerman(context) ? "'%input%' ist keine Zahl" : "'%input%' is no number"));

        imperat.execute(ann, "shop buy many");
        imperat.execute(jan, "shop buy viele");

        assertThat(ann.messages).containsExactly("reply: 'many' is no number");
        assertThat(jan.messages).containsExactly("reply: 'viele' ist keine Zahl");
        assertThat(printed).isEmpty();
    }

    @Test
    void theFunctionSeesTheCommandThatRuns() {
        var imperat = shop(config().responses(responses -> responses.registerContextual(
                ResponseKey.INVALID_NUMBER_FORMAT, context -> context.command().getName() + " " + context.arguments())));

        imperat.execute(ann, "shop buy many");

        assertThat(ann.messages).containsExactly("reply: shop [buy, many]");
    }

    @Test
    void nullKeepsTheDefaultText() {
        var imperat = shop(config().contextualResponse(ResponseKey.INVALID_NUMBER_FORMAT,
                context -> isGerman(context) ? GERMAN.get("args.parsing.invalid-number-format") : null));

        imperat.execute(ann, "shop buy many");
        imperat.execute(jan, "shop buy viele");

        assertThat(ann.messages).containsExactly("reply: Invalid integer format 'many'");
        assertThat(jan.messages).containsExactly("reply: 'viele' ist keine Zahl");
        assertThat(printed).isEmpty();
    }

    @Test
    void aFailingFunctionIsPrintedAndLeavesTheDefaultText() {
        var bug = new IllegalArgumentException("no such language");
        var imperat = shop(config().contextualResponse(ResponseKey.INVALID_NUMBER_FORMAT, context -> {
            throw bug;
        }));

        var result = imperat.execute(ann, "shop buy many");

        assertThat(ann.messages).containsExactly("reply: Invalid integer format 'many'");
        assertThat(printed).singleElement().satisfies(
                failure -> assertThat(failure).hasCause(bug).hasMessageContaining("args.parsing.invalid-number-format"));
        assertThat(result.getError()).as("the error of the command").isInstanceOfSatisfying(ResponseException.class,
                error -> assertThat(error.getResponseKey()).isEqualTo(ResponseKey.INVALID_NUMBER_FORMAT));
    }

    @Test
    void translationsThatCannotBeLoadedLeaveTheDefaultTextToo() {
        var imperat = shop(config().contextualResponse(ResponseKey.INVALID_NUMBER_FORMAT, context -> {
            throw new NoClassDefFoundError("Translations");
        }));

        imperat.execute(ann, "shop buy many");

        assertThat(ann.messages).containsExactly("reply: Invalid integer format 'many'");
        assertThat(printed).singleElement().satisfies(failure -> assertThat(failure).hasCauseInstanceOf(NoClassDefFoundError.class));
    }

    @Test
    void theDefaultTextIsTheOneThatWasRegisteredLast() {
        var imperat = shop(config()
                                   .response(ResponseKey.INVALID_NUMBER_FORMAT, () -> "not a number: %input%")
                                   .contextualResponse(ResponseKey.INVALID_NUMBER_FORMAT, context -> "replaced as well")
                                   .contextualResponse(ResponseKey.INVALID_NUMBER_FORMAT, context -> null));

        imperat.execute(ann, "shop buy many");

        assertThat(ann.messages).containsExactly("reply: not a number: many");
    }

    @Test
    void aPlainTextReplacesAFunction() {
        var imperat = shop(config()
                                   .contextualResponse(ResponseKey.INVALID_NUMBER_FORMAT, context -> "function")
                                   .response(ResponseKey.INVALID_NUMBER_FORMAT, () -> "text"));

        imperat.execute(ann, "shop buy many");

        assertThat(ann.messages).containsExactly("reply: text");
    }

    @Test
    void aKeyOfThePluginCanHaveADefaultText() {
        var imperat = shop(config()
                                   .response(CLOSED, () -> "Closed until %time%", "time")
                                   .contextualResponse(CLOSED, context -> isGerman(context) ? "Bis %time% geschlossen" : null));

        imperat.execute(ann, "shop open");
        imperat.execute(jan, "shop open");

        assertThat(ann.messages).containsExactly("reply: Closed until 8:00");
        assertThat(jan.messages).containsExactly("reply: Bis 8:00 geschlossen");
    }

    @Test
    void withoutADefaultTextAFailureIsPrintedAndNothingIsSent() {
        var bug = new IllegalStateException("no translations");
        var imperat = shop(config().contextualResponse(CLOSED, context -> {
            throw bug;
        }, "time"));

        imperat.execute(ann, "shop open");

        assertThat(ann.messages).isEmpty();
        assertThat(printed).singleElement().satisfies(failure -> assertThat(failure).hasCause(bug));
    }

    // ---------------------------------------------------------------- all keys

    @Test
    void theResolverTranslatesEveryMessage() {
        var imperat = shop(translated());

        for (Customer customer : List.of(ann, jan)) {
            imperat.execute(customer, "shop buy x");
            imperat.execute(customer, "shop buy");
            imperat.execute(customer, "shop secret");
            imperat.execute(customer, "shop crash");
            imperat.execute(customer, "shop buy 1 -coupon a -coupon b");
            imperat.execute(customer, "shop help");
        }

        assertThat(ann.messages).containsExactly(
                "reply: Invalid integer format 'x'",
                "error: Invalid command usage: '/shop buy'",
                "error: You probably meant '/shop buy <amount> [-coupon <value>]'",
                "error: You don't have permission to execute: 'shop' (denied by secret)",
                "error: An internal error occurred while executing this command.",
                "error: Flag 'coupon' was supplied more than once. Each flag may only appear once per command.",
                "reply: Help for /shop",
                "reply: /shop open",
                "reply: Displayed 1 help entry",
                "reply: Help for /shop",
                "reply: Displayed 0 help entries"
        );
        assertThat(jan.messages).containsExactly(
                "reply: 'x' ist keine Zahl",
                "error: Falsch: /shop buy",
                "error: Richtig: /shop buy <amount> [-coupon <value>]",
                "error: Verboten: shop (secret)",
                "error: Interner Fehler",
                "error: Doppelt: coupon",
                "reply: Hilfe zu /shop",
                "reply: /shop open",
                "reply: 1 Einträge",
                "reply: Hilfe zu /shop",
                "reply: 0 Einträge"
        );
    }

    @Test
    void theResolverHasTheLastWord() {
        var defaults = new ArrayList<String>();
        var imperat = shop(config()
                                   .response(CLOSED, () -> "Closed", "time")
                                   .contextualResponse(ResponseKey.INVALID_NUMBER_FORMAT, context -> "No number: %input%")
                                   .responses(responses -> responses.contentResolver((key, context, defaultText) -> {
                                       defaults.add(defaultText);
                                       return isGerman(context) ? GERMAN.get(key.getKey()) : null;
                                   })));

        for (Customer customer : List.of(ann, jan)) {
            imperat.execute(customer, "shop buy x");
            imperat.execute(customer, "shop open");
        }

        assertThat(defaults).containsExactly("No number: %input%", "Closed", "No number: %input%", "Closed");
        assertThat(ann.messages).containsExactly("reply: No number: x", "reply: Closed");
        assertThat(jan.messages).containsExactly("reply: 'x' ist keine Zahl", "reply: Geschlossen");
    }

    @Test
    void aFailingResolverIsPrintedAndLeavesTheRegisteredText() {
        var bug = new IllegalArgumentException("no such language");
        var imperat = shop(config()
                                   .contextualResponse(ResponseKey.INVALID_NUMBER_FORMAT, context -> "No number: %input%")
                                   .responseContentResolver((key, context, defaultText) -> {
                                       throw bug;
                                   }));

        imperat.execute(ann, "shop buy x");
        imperat.execute(ann, "shop secret");

        assertThat(ann.messages).containsExactly(
                "reply: No number: x", "error: You don't have permission to execute: 'shop' (denied by secret)");
        assertThat(printed).hasSize(2).allSatisfy(failure -> assertThat(failure).hasCause(bug));
    }

    @Test
    void aFailingResolverDoesNotHideWhyTheCommandFailed() {
        var imperat = shop(config().responseContentResolver((key, context, defaultText) -> {
            throw new IllegalArgumentException("no such language");
        }));

        imperat.execute(ann, "shop crash");

        assertThat(ann.messages).containsExactly("error: An internal error occurred while executing this command.");
        assertThat(printed).extracting(Throwable::getMessage).first().isEqualTo("crash");
        assertThat(printed).hasSize(2);
    }

    // ---------------------------------------------------------------- fetchers

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void anAsynchronousFetcherRunsTheFunctionAndTheResolver(boolean failing) throws Exception {
        var threads = Collections.synchronizedList(new ArrayList<Thread>());
        var imperat = shop(config().responseContentResolver((key, context, defaultText) -> {
            threads.add(Thread.currentThread());
            return isGerman(context) ? defaultText + "!" : null;
        }));
        imperat.config().getResponseRegistry().registerContextualResponse(ResponseKey.INVALID_NUMBER_FORMAT, context -> {
            threads.add(Thread.currentThread());
            if (failing) {
                throw new IllegalStateException("database is down");
            }
            return "No number: %input%";
        }, ResponseContentFetcher.async());
        var expected = failing ? "reply: Invalid integer format 'x'" : "reply: No number: x";

        for (Customer customer : List.of(ann, jan)) {
            imperat.execute(customer, "shop buy x");
            assertThat(customer.answered.await(10, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(ann.messages).containsExactly(expected);
        assertThat(jan.messages).containsExactly(expected + "!");
        assertThat(threads).hasSize(4).doesNotContain(Thread.currentThread());
        assertThat(printed).hasSize(failing ? 2 : 0);
    }

    @Test
    void theClosestUsageStaysBehindASlowErrorMessage() {
        var texts = new ArrayList<Runnable>();
        var imperat = shop(config());
        imperat.config().getResponseRegistry().registerContextualResponse(
                ResponseKey.INVALID_SYNTAX, context -> "Wrong: %invalid_usage%", text -> {
                    var fetched = new CompletableFuture<String>();
                    texts.add(() -> fetched.complete(text.get()));
                    return fetched;
                });

        imperat.execute(ann, "shop buy");
        assertThat(ann.messages).isEmpty();
        texts.forEach(Runnable::run);

        assertThat(ann.messages).containsExactly(
                "error: Wrong: /shop buy", "error: You probably meant '/shop buy <amount> [-coupon <value>]'");
    }

    @Test
    void aFetcherStillGetsTheRegisteredSupplierItself() {
        var fetched = new ArrayList<Supplier<String>>();
        Supplier<String> text = () -> "cached";
        var imperat = shop(config());
        imperat.config().getResponseRegistry().registerResponse(ResponseKey.INVALID_NUMBER_FORMAT, text, supplier -> {
            fetched.add(supplier);
            return CompletableFuture.completedFuture(supplier.get());
        });

        imperat.execute(ann, "shop buy x");

        assertThat(fetched).singleElement().isSameAs(text);
    }

    // ---------------------------------------------------------------- a text that cannot be computed

    /** A text fails at once, or only in the future that the fetcher returns. The fetcher itself can fail as well. */
    enum Breakdown {
        TEXT, ASYNCHRONOUS_TEXT, FETCHER;

        void register(TestImperat imperat, ResponseKey key) {
            var registry = imperat.config().getResponseRegistry();
            Supplier<String> broken = () -> {
                throw new IllegalStateException("BAD");
            };
            switch (this) {
                case TEXT -> registry.registerResponse(key, broken);
                case ASYNCHRONOUS_TEXT ->
                        registry.registerResponse(key, broken, text -> CompletableFuture.supplyAsync(text, Runnable::run));
                case FETCHER -> registry.registerContextualResponse(key, context -> "hi", text -> {
                    throw new RejectedExecutionException("BAD");
                });
            }
        }
    }

    @ParameterizedTest
    @EnumSource
    void aBrokenTextDoesNotHideAMissingPermission(Breakdown breakdown) {
        var imperat = shop(config());
        breakdown.register(imperat, ResponseKey.PERMISSION_DENIED);

        var result = imperat.execute(ann, "shop secret");

        assertThat(result.getError()).isInstanceOf(PermissionDeniedException.class);
        assertThat(ann.messages).isEmpty();
        assertThat(printed).singleElement().satisfies(failure -> assertThat(failure).hasStackTraceContaining("BAD"));
    }

    @ParameterizedTest
    @EnumSource
    void aBrokenTextDoesNotHideAnUnexpectedError(Breakdown breakdown) {
        var imperat = shop(config());
        breakdown.register(imperat, ResponseKey.UNHANDLED_EXCEPTION);

        var result = imperat.execute(ann, "shop crash");

        assertThat(result.getError()).hasStackTraceContaining("UnsupportedOperationException: crash");
        assertThat(ann.messages).isEmpty();
        assertThat(printed).hasSize(2);
        assertThat(printed.get(0)).hasMessage("crash");
        assertThat(printed.get(1)).hasStackTraceContaining("BAD");
    }

    @ParameterizedTest
    @EnumSource
    void aBrokenTextDoesNotHideWrongInput(Breakdown breakdown) {
        var imperat = shop(config());
        breakdown.register(imperat, ResponseKey.INVALID_NUMBER_FORMAT);

        var result = imperat.execute(ann, "shop buy x");

        assertThat(result.getError()).isInstanceOfSatisfying(ResponseException.class,
                error -> assertThat(error.getResponseKey()).isEqualTo(ResponseKey.INVALID_NUMBER_FORMAT));
        assertThat(ann.messages).isEmpty();
        assertThat(printed).singleElement().satisfies(failure -> assertThat(failure).hasStackTraceContaining("BAD"));
    }

    @ParameterizedTest
    @EnumSource
    void theClosestUsageIsStillShownAfterABrokenText(Breakdown breakdown) {
        var imperat = shop(config());
        breakdown.register(imperat, ResponseKey.INVALID_SYNTAX);

        imperat.execute(ann, "shop buy");

        assertThat(ann.messages).containsExactly("error: You probably meant '/shop buy <amount> [-coupon <value>]'");
        assertThat(printed).singleElement().satisfies(failure -> assertThat(failure).hasStackTraceContaining("BAD"));
    }

    /** Kotlin's {@code TODO()} throws an {@link Error} too. */
    @Test
    void anErrorInTheFunctionOrTheResolverLeavesTheDefaultText() {
        var imperat = shop(config()
                                   .contextualResponse(ResponseKey.PERMISSION_DENIED, context -> {
                                       throw new AssertionError("function");
                                   })
                                   .responseContentResolver((key, context, defaultText) -> {
                                       throw new AssertionError("resolver");
                                   }));

        var result = imperat.execute(ann, "shop secret");

        assertThat(result.getError()).isInstanceOf(PermissionDeniedException.class);
        assertThat(ann.messages).containsExactly("error: You don't have permission to execute: 'shop' (denied by secret)");
        assertThat(printed).extracting(failure -> failure.getCause().getMessage()).containsExactly("function", "resolver");
    }

    @Test
    void aResponseWithoutAnyTextIsPrinted() {
        var imperat = shop(config().contextualResponse(CLOSED, context -> null, "time"));

        imperat.execute(ann, "shop open");

        assertThat(ann.messages).isEmpty();
        assertThat(printed).singleElement().satisfies(failure -> assertThat(failure).hasMessageContaining("shop.closed"));
    }

    /** Nothing has used the returned future until now, so a plugin may have got away with this. */
    @Test
    void aResponseOfAPluginMayReturnNoFuture() {
        var imperat = shop(config().response(new Response(ResponseKey.INVALID_NUMBER_FORMAT, () -> "ignored") {
            @Override
            public <S extends CommandSource> CompletableFuture<Void> sendContent(
                    CommandContext<S> ctx, @Nullable PlaceholderDataProvider placeholders
            ) {
                ctx.source().warn("title");
                return null;
            }
        }));

        imperat.execute(ann, "shop buy x");

        assertThat(ann.messages).containsExactly("warn: title");
        assertThat(printed).isEmpty();
    }

    // ---------------------------------------------------------------- what used to be fixed texts

    @Test
    void aNewTextIsStillSentAsAnError() {
        var imperat = shop(config()
                                   .response(ResponseKey.PERMISSION_DENIED, () -> "No: %usage%")
                                   .contextualResponse(ResponseKey.INVALID_SYNTAX, context -> "What?")
                                   .contextualResponse(ResponseKey.CLOSEST_USAGE, context -> "%closest_usage%"));

        imperat.execute(ann, "shop secret");
        imperat.execute(ann, "shop buy");

        assertThat(ann.messages).containsExactly(
                "error: No: shop", "error: What?", "error: /shop buy <amount> [-coupon <value>]");
    }

    @Test
    void aResponseOfAPluginDecidesHowItIsSent() {
        var imperat = shop(config().response(new Response(ResponseKey.PERMISSION_DENIED, () -> "ignored") {
            @Override
            public <S extends CommandSource> CompletableFuture<Void> sendContent(
                    CommandContext<S> ctx, @Nullable PlaceholderDataProvider placeholders
            ) {
                ctx.source().warn("title");
                return CompletableFuture.completedFuture(null);
            }
        }));

        imperat.execute(ann, "shop secret");

        assertThat(ann.messages).containsExactly("warn: title");
    }

    @Test
    void theMessageForUnhandledExceptionsCanStillBeChangedAtAnyTime() {
        var imperat = shop(config());
        imperat.execute(ann, "shop crash");
        imperat.config().setUnhandledExceptionMessage("Ask an admin");
        imperat.execute(ann, "shop crash");

        assertThat(ann.messages).containsExactly(
                "error: An internal error occurred while executing this command.", "error: Ask an admin");
    }

    /** {@code $1} and {@code \} mean something in the replacement of a regular expression. */
    @ParameterizedTest
    @ValueSource(strings = {"$1", "$", "\\", "\\$5", "100%", "%input%"})
    void theInputIsShownAsTyped(String input) {
        var imperat = shop(config());

        imperat.execute(ann, "shop buy " + input);
        imperat.execute(ann, "shop " + input);

        assertThat(ann.messages.get(0)).isEqualTo("reply: Invalid integer format '" + input + "'");
        assertThat(ann.messages.get(1)).isEqualTo("error: Invalid command usage: '/shop " + input + "'");
    }

    @Test
    void textsCanBeComputedAtOnce() {
        var imperat = shop(translated());
        var response = imperat.config().getResponseRegistry().getResponse(ResponseKey.HELP_HEADER);
        var context = imperat.config().getContextFactory().createDummyContext(imperat);

        assertThat(response.getText(context, null)).isEqualTo("Help for %label%");
        assertThatThrownBy(() -> response.getText(context, PlaceholderDataProvider.createDefault().with("typo", "x")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("typo");
    }

    // ---------------------------------------------------------------- overloads

    static String sameForAll() {
        return "same";
    }

    static String perSource(CommandContext<?> context) {
        return ((Customer) context.source()).language.getLanguage();
    }

    static String overloaded() {
        return "overloaded";
    }

    static String overloaded(CommandContext<?> context) {
        return "wrong one";
    }

    /** All of these have to compile. The Kotlin calls are in {@code KotlinResponseTest}. */
    @Test
    void lambdasAndMethodReferencesFindTheirMethod() {
        var registry = config().build().config().getResponseRegistry();
        var context = contextOf(jan);

        registry.registerResponse(CLOSED, String::new);
        assertThat(registry.getResponse(CLOSED).getText(context, null)).isEmpty();
        registry.registerResponse(CLOSED, ContextualResponseTest::overloaded, "time");
        assertThat(registry.getResponse(CLOSED).getText(context, null)).isEqualTo("overloaded");
        registry.registerResponse(CLOSED, ContextualResponseTest::sameForAll, ResponseContentFetcher.async(), "time");
        assertThat(registry.getResponse(CLOSED).getText(context, null)).isEqualTo("same");

        registry.registerContextualResponse(CLOSED, ContextualResponseTest::perSource);
        assertThat(registry.getResponse(CLOSED).getText(context, null)).isEqualTo("de");
        registry.registerContextualResponse(CLOSED, (CommandContext<TestCommandSource> ctx) -> ctx.source().origin() + "");
        assertThat(registry.getResponse(CLOSED).getText(context, null)).isEqualTo(System.out.toString());
        registry.registerContextualResponse(CLOSED, ctx -> ctx.source().name(), "time");
        assertThat(registry.getResponse(CLOSED).getText(context, null)).isEqualTo("CONSOLE");
        Function<Object, String> anything = String::valueOf;
        registry.registerContextualResponse(CLOSED, anything, ResponseContentFetcher.async(), "time");
        assertThat(registry.getResponse(CLOSED).getText(context, null)).isEqualTo(context.toString());
    }

    // ---------------------------------------------------------------- fixtures

    private static CommandContext<TestCommandSource> contextOf(Customer customer) {
        var imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(new Shop());
        return imperat.config().getContextFactory().createContext(imperat, customer, imperat.getCommand("shop"), "shop",
                ArgumentInput.empty());
    }

    private TestImperatConfig config() {
        return TestImperatConfig.builder()
                       .permissionChecker((source, permission) -> permission == null || source.hasPermission(permission))
                       .contextArgumentProvider(
                               TypeWrap.ofParameterized(CommandHelp.class, TestCommandSource.class).getType(),
                               (context, parameter) -> CommandHelp.create(context))
                       .throwablePrinter(printed::add);
    }

    private TestImperatConfig translated() {
        return config().responseContentResolver(
                (key, context, defaultText) -> isGerman(context) ? GERMAN.get(key.getKey()) : null);
    }

    private static TestImperat shop(TestImperatConfig config) {
        var imperat = config.build();
        imperat.registerCommand(new Shop());
        return imperat;
    }

    private static boolean isGerman(CommandContext<TestCommandSource> context) {
        return context.source() instanceof Customer customer && customer.language == Locale.GERMAN;
    }

    private static final class Customer extends TestCommandSource {

        final Locale language;
        final List<String> messages = Collections.synchronizedList(new ArrayList<>());
        final CountDownLatch answered = new CountDownLatch(1);

        Customer(Locale language) {
            super(System.out);
            this.language = language;
        }

        @Override
        public void reply(String message) {
            receive("reply: " + message);
        }

        @Override
        public void warn(String message) {
            receive("warn: " + message);
        }

        @Override
        public void error(String message) {
            receive("error: " + message);
        }

        private void receive(String message) {
            messages.add(message);
            answered.countDown();
        }
    }

    @RootCommand("shop")
    public static final class Shop {

        @SubCommand("buy")
        public void buy(TestCommandSource source, @Named("amount") int amount, @Flag("coupon") String coupon) {
            source.reply("bought " + amount);
        }

        @SubCommand("open")
        public void open(TestCommandSource source) throws ResponseException {
            throw ResponseException.of(CLOSED).withPlaceholder("time", "8:00");
        }

        @SubCommand("secret")
        @Permission("shop.secret")
        public void secret(TestCommandSource source) {
            source.reply("secret");
        }

        @SubCommand("crash")
        public void crash(TestCommandSource source) {
            throw new UnsupportedOperationException("crash");
        }

        @SubCommand("help")
        public void help(TestCommandSource source, CommandHelp<TestCommandSource> help) {
            help.show(HelpQuery.<TestCommandSource>builder().filter(pathway -> pathway.formatted().equals("open")).build());
            help.show(HelpQuery.<TestCommandSource>builder().filter(pathway -> false).build());
        }
    }
}
