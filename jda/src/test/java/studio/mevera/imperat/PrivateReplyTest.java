package studio.mevera.imperat;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.requests.restaction.MessageCreateAction;
import net.dv8tion.jda.api.utils.messages.MessageCreateData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import studio.mevera.imperat.annotations.base.AnnotationFactory;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.ExternalSubCommand;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.ParseOrder;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.PrivateReply;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Shortcut;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static studio.mevera.imperat.SlashInvoker.text;

/** Who sees the answers of a command, depending on {@link PrivateReply} and the config. */
@DisplayName("Private replies")
final class PrivateReplyTest {

    private static MessageCreateData message(String text) {
        return MessageCreateData.fromContent(text);
    }

    /** A command {@code run} that answers in a way of its own. */
    private static Command<JdaCommandSource> run(JdaImperat<JdaCommandSource> imperat, Consumer<JdaCommandSource> answers) {
        return Command.create(imperat, "run")
                       .pathway(CommandPathway.<JdaCommandSource>builder().execute((source, ctx) -> answers.accept(source)))
                       .build();
    }

    // ---------------------------------------------------------------- slash commands

    @Nested
    final class Slash {

        private final FakeInteraction interaction = new FakeInteraction();

        private List<String> channelAfter(Object command, String path, Map<String, OptionMapping> options) {
            return channelAfter(new SlashInvoker(), command, path, options);
        }

        private List<String> channelAfter(SlashInvoker invoker, Object command, String path, Map<String, OptionMapping> options) {
            invoker.register(path.split(" ")[0], command);
            invoker.invoke(interaction.event(), path, options);
            return interaction.channel();
        }

        private List<String> channelAfter(Consumer<JdaCommandSource> answers) {
            var invoker = new SlashInvoker(JdaImperat.builder(SlashInvoker.jda()).privateReplies(true));
            invoker.register(run(invoker.imperat(), answers));
            invoker.invoke(interaction.event(), "run", Map.of());
            return interaction.channel();
        }

        @Test
        void theThinkingMessageIsPrivateBeforeTheCommandRuns() {
            var seen = new AtomicReference<List<String>>();

            channelAfter(source -> seen.set(interaction.channel()));

            assertThat(seen.get()).containsExactly("private thinking…");
        }

        @Test
        void everyAnswerIsPrivateAndNothingIsDeleted() {
            var message = new AtomicReference<CompletableFuture<Message>>();

            assertThat(channelAfter(source -> {
                source.reply("one");
                message.set(source.send(message("two")));
                source.sendPrivately(message("three"));
                source.warn("four");
                source.error("five");
                source.reply("six");
            })).containsExactly("private one", "private two", "private three", "private ⚠️ four", "private ❌ five", "private six");

            assertThat(interaction.requests()).containsExactly(
                    "defer", "send one", "send two", "send three", "send ⚠️ four", "send ❌ five", "send six");
            assertThat(message.get().join().getContentRaw()).isEqualTo("two");
        }

        @Test
        void anErrorAsTheFirstAnswerReplacesTheThinkingMessage() {
            assertThat(channelAfter(source -> {
                source.error("no");
                source.reply("but this");
            })).containsExactly("private ❌ no", "private but this");

            assertThat(interaction.requests()).containsExactly("defer", "send ❌ no", "send but this");
        }

        @Test
        void answersDoNotWaitForDiscord() {
            interaction.hold();

            channelAfter(source -> {
                source.error("one");
                source.sendPrivately(message("two"));
                source.send(message("three"));
            });

            assertThat(interaction.requests()).containsExactly("defer", "send ❌ one", "send two", "send three");
        }

        @Test
        void anAnswerAfterAFailedOneIsPrivateToo() {
            interaction.refuse("send one");

            assertThat(channelAfter(source -> {
                source.send(message("one"));
                source.reply("two");
                source.reply("three");
            })).containsExactly("private two", "private three");
        }

        @Test
        void answersPastTheSourceArePrivateUnlessTheCommandSaysOtherwise() {
            assertThat(channelAfter(source -> {
                source.reply("one");
                source.slashEvent().getHook().sendMessage("two").queue();
                source.slashEvent().getHook().sendMessage("three").setEphemeral(false).queue();
            })).containsExactly("private one", "private two", "public three");
        }

        @Test
        void answersOfTheSourceStayPrivateWhateverTheHookIsSetTo() {
            assertThat(channelAfter(source -> {
                source.reply("one");
                source.slashEvent().getHook().setEphemeral(false);
                source.send(message("two"));
                source.reply("three");
            })).containsExactly("private one", "private two", "private three");
        }

        @Test
        void theSourceTellsIt() {
            var told = new ArrayList<Boolean>();

            channelAfter(source -> told.add(source.repliesPrivately()));
            new SlashInvoker().register("token", new Token(told)).invoke("token show", Map.of());
            new SlashInvoker().register("token", new Token(told)).invoke("token help", Map.of());

            assertThat(told).containsExactly(true, true, false);
        }

        @Test
        void withoutTheSettingEverythingStaysPublic() {
            var invoker = new SlashInvoker();
            invoker.register(run(invoker.imperat(), source -> {
                source.reply("one");
                source.slashEvent().getHook().sendMessage("two").queue();
            }));

            invoker.invoke(interaction.event(), "run", Map.of());

            assertThat(interaction.channel()).containsExactly("public one", "public two");
        }

        @ParameterizedTest
        @CsvSource({
                "token show, private show",
                "token help, public help",
                "token key reset, private reset",
                "token key public, public public",
                "token external, private external",
                "token legacy list, private list",
                "tokenhelp, public help",
                "tokenreset, private reset",
        })
        void theAnnotationNearestToTheMethodDecides(String path, String answer) {
            var invoker = new SlashInvoker().register("token", new Token(new ArrayList<>()));

            invoker.invoke(interaction.event(), path, Map.of());

            assertThat(interaction.channel()).containsExactly(answer);
        }

        @ParameterizedTest
        @CsvSource({
                "vault item list, private list",
                "vault item add, public add",
                "vault open, private open",
                "report, public report",
                "itemhelp, public itemhelp",
        })
        void theClassOfACommandDecidesForItsOwnPathwaysOnly(String path, String answer) {
            assertThat(channelAfter(new Vault(), path, Map.of())).containsExactly(answer);
        }

        @ParameterizedTest
        @CsvSource({"quickreport, public", "quickadd, public", "quickopen, private"})
        void aShortcutIsAsPrivateAsItsPathway(String shortcut, String visibility) {
            assertThat(channelAfter(new Vault(), shortcut, Map.of())).singleElement().asString().startsWith(visibility);
        }

        @Test
        void onlyTheAnnotatedMethodOfAClassIsPrivate() {
            var invoker = new SlashInvoker().register("bank", new Bank());
            var other = new FakeInteraction();

            invoker.invoke(interaction.event(), "bank balance", Map.of());
            invoker.invoke(other.event(), "bank rates", Map.of());

            assertThat(interaction.channel()).containsExactly("private balance");
            assertThat(other.channel()).containsExactly("public rates");
        }

        @Test
        void overloadsOfOneSlashCommandAreAllPrivateIfOneIs() {
            assertThat(channelAfter(new Overloaded(), "find", Map.of("name", text("bob")))).containsExactly("private bob");
            assertThat(channelAfter(new OverloadedLiterals(), "seek one", Map.of("name", text("bob"))))
                    .containsExactly("private bob", "private one bob");
        }

        @Test
        void aRootCommandInsideAnotherOneHasItsOwnSetting() {
            assertThat(channelAfter(new Outer(), "inner", Map.of())).containsExactly("public inner");
        }

        @Test
        void anAnnotationReplacerCanProvideIt() {
            var invoker = new SlashInvoker();
            invoker.imperat().registerAnnotationReplacer(Hidden.class, (element, hidden) -> List.of(
                    AnnotationFactory.create(PrivateReply.class)));

            assertThat(channelAfter(invoker, new Replaced(), "replaced", Map.of())).containsExactly("private replaced");
        }

        @Test
        void theAnnotationBeatsTheConfig() {
            var invoker = new SlashInvoker(JdaImperat.builder(SlashInvoker.jda()).privateReplies(true));

            assertThat(channelAfter(invoker, new Token(new ArrayList<>()), "token help", Map.of())).containsExactly("public help");
        }

        @Test
        void theConfigIsAskedForTheFullNameOfTheCommand() {
            var asked = new ArrayList<String>();
            var invoker = new SlashInvoker(JdaImperat.builder(SlashInvoker.jda()).privateReplies(path -> {
                synchronized (asked) {
                    asked.add(path);
                }
                return path.equals("bank rates");
            }));

            assertThat(channelAfter(invoker, new Bank(), "bank rates", Map.of())).containsExactly("private rates");
            invoker.register("warp", new Warp());
            synchronized (asked) {
                assertThat(asked).contains("bank rates", "warp old list-all-by-name", "warp spawn delete").doesNotContain("bank balance");
            }
        }

        @Test
        void aRefusedCommandAnswersInPlaceOfThePrivateThinkingMessage() {
            var invoker = new SlashInvoker(JdaImperat.builder(SlashInvoker.jda())
                                                   .privateReplies(true)
                                                   .permissionChecker((source, permission) -> false));

            assertThat(channelAfter(invoker, new Secured(), "secured", Map.of()))
                    .containsExactly("private ❌ You don't have permission to use this command.");
            assertThat(interaction.requests()).hasSize(2);
        }
    }

    // ---------------------------------------------------------------- text commands

    @Nested
    final class Text {

        private final JDA jda = SlashInvoker.jda();
        private final List<String> channel = new ArrayList<>();
        private final JdaTextCommands.Builder text = JdaTextCommands.builder().typing(false).privateReplies((event, data) -> {
            channel.add("private " + data.getContent());
            return CompletableFuture.completedFuture(null);
        });

        private JdaConfigBuilder<JdaCommandSource> config() {
            when(jda.getSelfUser().getId()).thenReturn("42");
            return JdaImperat.builder(jda).textCommands(text.build());
        }

        private void dispatch(JdaImperat<JdaCommandSource> imperat, String content) {
            MessageReceivedEvent event = mock(MessageReceivedEvent.class, RETURNS_DEEP_STUBS);
            when(event.getJDA()).thenReturn(jda);
            when(event.getMessage().getContentRaw()).thenReturn(content);
            when(event.getAuthor().getId()).thenReturn("1");
            when(event.isFromGuild()).thenReturn(true);
            when(event.getMessage().reply(any(MessageCreateData.class))).thenAnswer(call -> {
                MessageCreateAction action = mock(MessageCreateAction.class);
                when(action.mentionRepliedUser(anyBoolean())).thenReturn(action);
                when(action.failOnInvalidReply(anyBoolean())).thenReturn(action);
                when(action.submit()).thenAnswer(submit -> {
                    channel.add("public " + call.<MessageCreateData>getArgument(0).getContent());
                    return CompletableFuture.completedFuture(mock(Message.class));
                });
                return action;
            });
            assertThat(imperat.dispatchText(event)).isTrue();
        }

        @Test
        void answersGoThroughThePrivateReplierButErrorsStayVisible() {
            var messages = new ArrayList<CompletableFuture<Message>>();
            var imperat = config().privateReplies(true).build();
            imperat.registerSimpleCommand(run(imperat, source -> {
                source.reply("one");
                messages.add(source.send(message("two")));
                source.sendPrivately(message("three"));
                source.warn("four");
                source.error("five");
            }));

            dispatch(imperat, "!run");

            assertThat(channel).containsExactly("private one", "private two", "private three", "public ⚠️ four", "public ❌ five");
            assertThat(messages.get(0)).as("there is no message the command could edit").isCompletedWithValue(null);
        }

        @Test
        void withoutTheSettingOnlySendPrivatelyIsPrivate() {
            var messages = new ArrayList<CompletableFuture<Message>>();
            var imperat = config().build();
            imperat.registerSimpleCommand(run(imperat, source -> {
                source.reply("one");
                messages.add(source.send(message("two")));
                source.sendPrivately(message("three"));
                source.error("four");
            }));

            dispatch(imperat, "!run");

            assertThat(channel).containsExactly("public one", "public two", "private three", "public ❌ four");
            assertThat(messages.get(0).join()).isNotNull();
        }

        @Test
        void aSourceWithoutAPrivateReplierAnswersInTheChannel() {
            var message = mock(MessageReceivedEvent.class, RETURNS_DEEP_STUBS);
            when(message.getMessage().reply(any(MessageCreateData.class)).mentionRepliedUser(false).failOnInvalidReply(false).submit())
                    .thenReturn(CompletableFuture.completedFuture(mock(Message.class)));
            var source = JdaCommandSource.ofMessage(message, "run", "run", null);

            source.replyPrivately();

            assertThat(source.send(message("one"))).isCompleted();
        }

        @ParameterizedTest
        @CsvSource({
                "!token show, private show",
                "!token help, public help",
                "!token key reset, private reset",
                "!token legacy list, private list",
                "!tokenhelp, public help",
                "!tokenreset, private reset",
        })
        void theAnnotationNearestToTheMethodDecides(String input, String answer) {
            var imperat = config().build();
            imperat.registerCommand(new Token(new ArrayList<>()));

            dispatch(imperat, input);

            assertThat(channel).containsExactly(answer);
        }

        @ParameterizedTest
        @CsvSource({
                "!vault item list, private list",
                "!vault item add, public add",
                "!vault open, private open",
                "!report, public report",
        })
        void theClassOfACommandDecidesForItsOwnPathwaysOnly(String input, String answer) {
            var imperat = config().build();
            imperat.registerCommand(new Vault());

            dispatch(imperat, input);

            assertThat(channel).containsExactly(answer);
        }

        @Test
        void eachOverloadIsOnItsOwn() {
            var imperat = config().build();
            imperat.registerCommand(new Overloaded());

            dispatch(imperat, "!find 5");
            dispatch(imperat, "!find bob");

            assertThat(channel).containsExactly("private 5", "public bob");
        }

        @Test
        void theConfigIsAskedForTheNameOfTheSlashCommand() {
            var imperat = config().privateReplies(path -> path.equals("warp spawn delete")).build();
            imperat.registerCommand(new Warp());

            dispatch(imperat, "!warp spawn delete");
            dispatch(imperat, "!warp old list all-by-name");

            assertThat(channel).containsExactly("private delete", "public list");
        }

        @Test
        void aPrivateCommandStaysPrivateAfterItHasRunAPublicOne() {
            var imperat = config().privateReplies(path -> path.equals("run")).build();
            imperat.registerCommand(new Bank());
            imperat.registerSimpleCommand(run(imperat, source -> {
                imperat.execute(source, "bank rates");
                source.reply("mine");
            }));

            dispatch(imperat, "!run");

            assertThat(channel).last().isEqualTo("private mine");
        }
    }

    // ---------------------------------------------------------------- commands

    @RootCommand("token")
    @PrivateReply
    @ExternalSubCommand(External.class)
    public static final class Token {

        private final List<Boolean> told;

        Token(List<Boolean> told) {
            this.told = told;
        }

        @SubCommand("show")
        public void show(JdaCommandSource source) {
            told.add(source.repliesPrivately());
            source.reply("show");
        }

        @SubCommand("help")
        @PrivateReply(false)
        @Shortcut("tokenhelp")
        public void help(JdaCommandSource source) {
            told.add(source.repliesPrivately());
            source.reply("help");
        }

        @PathwayCommand("token legacy list")
        public void legacy(JdaCommandSource source) {
            source.reply("list");
        }

        @SubCommand("key")
        public static final class Key {

            @SubCommand("reset")
            @Shortcut("tokenreset")
            public void reset(JdaCommandSource source) {
                source.reply("reset");
            }

            @SubCommand("public")
            @PrivateReply(false)
            public void show(JdaCommandSource source) {
                source.reply("public");
            }
        }
    }

    @SubCommand("external")
    public static final class External {

        @Execute
        public void external(JdaCommandSource source) {
            source.reply("external");
        }
    }

    /** Declares pathways of several commands, each of which may be that of a class around it or not. */
    @RootCommand("vault")
    @PrivateReply
    public static final class Vault {

        @PathwayCommand("vault item list")
        public void list(JdaCommandSource source) {
            source.reply("list");
        }

        @PathwayCommand("report")
        @Shortcut("quickreport")
        public void report(JdaCommandSource source) {
            source.reply("report");
        }

        @SubCommand("item")
        @PrivateReply(false)
        public static final class Item {

            @PathwayCommand("vault item add")
            @Shortcut("quickadd")
            public void add(JdaCommandSource source) {
                source.reply("add");
            }

            @PathwayCommand("vault open")
            @Shortcut("quickopen")
            public void open(JdaCommandSource source) {
                source.reply("open");
            }
        }

        @SubCommand("secrets")
        @PrivateReply
        public static final class Secrets {

            @PathwayCommand("itemhelp")
            public void help(JdaCommandSource source) {
                source.reply("itemhelp");
            }
        }
    }

    @RootCommand("bank")
    public static final class Bank {

        @SubCommand("balance")
        @PrivateReply
        public void balance(JdaCommandSource source) {
            source.reply("balance");
        }

        @SubCommand("rates")
        public void rates(JdaCommandSource source) {
            source.reply("rates");
        }
    }

    @RootCommand("find")
    public static final class Overloaded {

        @Execute
        @ParseOrder(1)
        @PrivateReply
        public void byId(JdaCommandSource source, @Named("id") int id) {
            source.reply("" + id);
        }

        @Execute
        @ParseOrder(2)
        @PrivateReply(false)
        public void byName(JdaCommandSource source, @Named("name") String name) {
            source.reply(name);
        }
    }

    public static final class OverloadedLiterals {

        @PathwayCommand("seek one <name>")
        public void one(JdaCommandSource source, @Named("name") String name) {
            source.reply("one " + name);
        }

        @PathwayCommand("seek one <name> <page>")
        @PrivateReply
        public void page(JdaCommandSource source, @Named("name") String name, @Named("page") int page) {
            source.reply("page");
        }
    }

    public static final class Warp {

        @PathwayCommand("warp old list all-by-name")
        public void list(JdaCommandSource source) {
            source.reply("list");
        }

        @PathwayCommand("warp spawn delete")
        public void delete(JdaCommandSource source) {
            source.reply("delete");
        }
    }

    @RootCommand("outer")
    @PrivateReply
    public static final class Outer {

        @Execute
        public void outer(JdaCommandSource source) {
            source.reply("outer");
        }

        @RootCommand("inner")
        public static final class Inner {

            @Execute
            public void inner(JdaCommandSource source) {
                source.reply("inner");
            }
        }
    }

    @Retention(RetentionPolicy.RUNTIME)
    public @interface Hidden {
    }

    @RootCommand("replaced")
    public static final class Replaced {

        @Hidden
        @Execute
        public void replaced(JdaCommandSource source) {
            source.reply("replaced");
        }
    }

    @RootCommand("secured")
    @studio.mevera.imperat.annotations.types.Permission("secured")
    public static final class Secured {

        @Execute
        public void secured(JdaCommandSource source) {
            source.reply("secured");
        }
    }
}
