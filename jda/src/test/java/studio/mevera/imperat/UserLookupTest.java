package studio.mevera.imperat;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.requests.restaction.CacheRestAction;
import net.dv8tion.jda.api.utils.messages.MessageCreateData;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.DefaultProvider;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.DefaultValueProvider;
import studio.mevera.imperat.command.arguments.Either;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.events.types.CommandPreProcessEvent;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.type.UserArgument;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static studio.mevera.imperat.SlashInvoker.text;

/** Users that are neither carried by the command nor cached come from Discord, without holding the event thread. */
@DisplayName("User lookups of received commands")
@Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
final class UserLookupTest {

    private static final long LEFT = 100000000000000001L;
    private static final long OTHER = 100000000000000002L;
    private static final long CACHED = 100000000000000003L;
    private static final long MENTIONED = 100000000000000004L;

    /** What the handlers received, with the thread they ran on. */
    private final BlockingQueue<Call> calls = new LinkedBlockingQueue<>();
    private final BlockingQueue<String> answers = new LinkedBlockingQueue<>();
    private final List<Long> lookups = new CopyOnWriteArrayList<>();
    /** The lookups that Discord answers later, by user ID. */
    private final Map<Long, CompletableFuture<User>> pending = new ConcurrentHashMap<>();

    private volatile boolean shutDown;
    private JDA jda;

    private record Call(String received, Thread thread) {

    }

    @BeforeEach
    void setup() {
        jda = mock(JDA.class, RETURNS_DEEP_STUBS);
        when(jda.getSelfUser().getId()).thenReturn("42");
        when(jda.updateCommands().addCommands(anyCollection()).submit()).thenReturn(CompletableFuture.completedFuture(List.of()));
        User cached = user(CACHED);
        when(jda.getUserById(anyLong())).thenAnswer(call -> call.<Long>getArgument(0) == CACHED ? cached : null);
        when(jda.retrieveUserById(anyLong())).thenAnswer(call -> {
            if (shutDown) {
                throw new IllegalStateException("shut down");
            }
            long id = call.getArgument(0);
            @SuppressWarnings("unchecked")
            CacheRestAction<User> action = mock(CacheRestAction.class);
            when(action.submit()).thenAnswer(ignored -> {
                lookups.add(id);
                return pending.computeIfAbsent(id, missing -> new CompletableFuture<>());
            });
            return action;
        });
    }

    // ---------------------------------------------------------------- the event thread

    @Test
    void aTypedIdDoesNotHoldTheEventThread() throws Exception {
        var imperat = textCommands(new Ban());

        assertThat(imperat.dispatchText(message("!ban " + LEFT + " spamming"))).isTrue();

        assertThat(lookups).containsExactly(LEFT);
        assertThat(calls).isEmpty();
        answer(LEFT);
        assertThat(nextCall().received()).isEqualTo("ban " + LEFT + " spamming");
        assertThat(lookups).containsExactly(LEFT);
    }

    /** JDA refuses {@code complete()} on the thread that hands out an answer, and handlers may use it. */
    @Test
    void theHandlerDoesNotRunOnTheThreadThatDeliversTheUser() throws Exception {
        var imperat = textCommands(new Ban());
        imperat.dispatchText(message("!ban " + LEFT));

        answer(LEFT);

        assertThat(nextCall().thread()).isNotSameAs(Thread.currentThread());
    }

    @Test
    void commandsThatNeedNoLookupRunInOrderOnTheEventThread() throws Exception {
        var imperat = textCommands(new Ban());

        imperat.dispatchText(message("!ban " + LEFT + " first"));
        imperat.dispatchText(message("!ban <@" + MENTIONED + "> second"));
        imperat.dispatchText(message("!ban " + CACHED + " third"));

        assertThat(calls).containsExactly(
                new Call("ban " + MENTIONED + " second", Thread.currentThread()),
                new Call("ban " + CACHED + " third", Thread.currentThread()));
        calls.clear();
        answer(LEFT);
        assertThat(nextCall().received()).isEqualTo("ban " + LEFT + " first");
    }

    @Test
    void anIdThatIsNotReadAsAUserIsNotLookedUp() {
        var imperat = textCommands(new Ban(), new Purge());

        imperat.dispatchText(message("!ban <@" + MENTIONED + "> see https://discord.com/channels/" + LEFT + "/" + OTHER));
        imperat.dispatchText(message("!purge " + LEFT));

        assertThat(calls).extracting(Call::received).containsExactly(
                "ban " + MENTIONED + " see https://discord.com/channels/" + LEFT + "/" + OTHER, "purge " + LEFT);
        assertThat(calls).extracting(Call::thread).containsOnly(Thread.currentThread());
        assertThat(lookups).isEmpty();
    }

    @Test
    void theStagesBeforeTheHandlerRunOnce() throws Exception {
        var imperat = textCommands(new Ban());
        var preProcessed = new AtomicInteger();
        imperat.listen(CommandPreProcessEvent.class, event -> preProcessed.incrementAndGet());

        imperat.dispatchText(message("!ban " + LEFT));
        answer(LEFT);

        nextCall();
        assertThat(preProcessed).hasValue(1);
        assertThat(calls).isEmpty();
    }

    @Test
    void aMemberWithoutPermissionCausesNoLookup() {
        var imperat = textCommands(builder -> builder.permissionChecker((source, permission) -> !"secret".equals(permission)), new Secret());

        imperat.dispatchText(message("!secret " + LEFT));

        assertThat(lookups).isEmpty();
        assertThat(calls).isEmpty();
    }

    // ---------------------------------------------------------------- failures before the command runs

    @Test
    void aFailingPermissionCheckReachesTheErrorHandler() throws Exception {
        var imperat = textCommands(builder -> failingPermissionCheck(builder, () -> true), new Secret());

        imperat.dispatchText(message("!secret <@" + MENTIONED + ">"));
        assertThat(nextAnswer()).contains("handled db down");
        imperat.dispatchText(message("!secret " + LEFT));
        assertThat(nextAnswer()).contains("handled db down");

        assertThat(answers).isEmpty();
        assertThat(lookups).isEmpty();
        assertThat(calls).isEmpty();
    }

    @Test
    void aFailingPermissionCheckOfACommandWithADefaultUserReachesTheErrorHandler() throws Exception {
        var imperat = textCommands(builder -> failingPermissionCheck(builder, () -> true), new SecretOwner());

        imperat.dispatchText(message("!secretowner"));

        assertThat(nextAnswer()).contains("handled db down");
        assertThat(lookups).isEmpty();
    }

    @Test
    void aPermissionCheckThatFailsAfterTheLookupReachesTheErrorHandler() throws Exception {
        var down = new AtomicBoolean();
        var imperat = textCommands(builder -> failingPermissionCheck(builder, down::get), new Secret());

        imperat.dispatchText(message("!secret " + LEFT + " " + OTHER));
        assertThat(lookups).containsExactly(LEFT);
        down.set(true);
        answer(LEFT);

        assertThat(nextAnswer()).contains("handled db down");
        assertThat(answers.poll(200, TimeUnit.MILLISECONDS)).isNull();
        assertThat(calls).isEmpty();
    }

    // ---------------------------------------------------------------- unknown users

    @Test
    void aUserDiscordDoesNotKnowIsAnUnknownUser() throws Exception {
        var imperat = textCommands(new Ban());

        imperat.dispatchText(message("!ban " + LEFT));
        pending.get(LEFT).completeExceptionally(new IllegalStateException("10013: Unknown User"));

        assertThat(nextAnswer()).contains("Unknown user: " + LEFT);
        assertThat(lookups).containsExactly(LEFT);
        assertThat(calls).isEmpty();
        assertThat(answers).isEmpty();
    }

    @Test
    void aLookupThatCannotBeSentIsAnUnknownUser() throws Exception {
        var imperat = textCommands(new Ban());
        shutDown = true;

        imperat.dispatchText(message("!ban " + LEFT));

        assertThat(nextAnswer()).contains("Unknown user: " + LEFT);
    }

    @Test
    void aSlowLookupIsGivenUpAfterFiveSeconds() throws Exception {
        var imperat = textCommands(new Ban());
        long start = System.nanoTime();

        imperat.dispatchText(message("!ban " + LEFT));

        assertThat(System.nanoTime() - start).isLessThan(TimeUnit.SECONDS.toNanos(4));
        assertThat(nextAnswer()).contains("Unknown user: " + LEFT);
        assertThat(System.nanoTime() - start).isGreaterThan(TimeUnit.MILLISECONDS.toNanos(4900));
        assertThat(pending.get(LEFT)).isCancelled();
        assertThat(lookups).containsExactly(LEFT);
    }

    // ---------------------------------------------------------------- the types that read a user

    @Test
    void everyUserOfAListIsLookedUp() throws Exception {
        answer(LEFT);
        answer(OTHER);

        textCommands(new Many()).dispatchText(message("!many " + LEFT + " <@" + MENTIONED + "> " + OTHER + " " + LEFT));

        assertThat(nextCall().received()).isEqualTo("many " + List.of(LEFT, MENTIONED, OTHER, LEFT));
        assertThat(lookups).containsExactly(LEFT, OTHER);
    }

    @Test
    void anOptionalUserIsLookedUpWhenItIsTyped() throws Exception {
        answer(LEFT);
        var imperat = textCommands(new Profile());

        imperat.dispatchText(message("!profile"));
        imperat.dispatchText(message("!profile " + LEFT));

        assertThat(nextCall()).isEqualTo(new Call("profile nobody", Thread.currentThread()));
        assertThat(nextCall().received()).isEqualTo("profile " + LEFT);
    }

    @Test
    void anEitherFallsBackOnlyIfDiscordDoesNotKnowTheUser() throws Exception {
        answer(LEFT);
        pending.put(OTHER, CompletableFuture.failedFuture(new IllegalStateException("10013: Unknown User")));
        var imperat = textCommands(new Find());

        imperat.dispatchText(message("!find " + LEFT));
        assertThat(nextCall().received()).isEqualTo("find user " + LEFT);
        imperat.dispatchText(message("!find " + OTHER));
        assertThat(nextCall().received()).isEqualTo("find text " + OTHER);
    }

    @Test
    void theUserOfAFlagIsLookedUp() throws Exception {
        answer(LEFT);

        textCommands(new Log()).dispatchText(message("!log hello -by " + LEFT));

        assertThat(nextCall().received()).isEqualTo("log hello by " + LEFT);
    }

    @Test
    void aTypeThatDelegatesToTheUserTypeIsCovered() throws Exception {
        answer(LEFT);
        answer(OTHER);
        var imperat = textCommands(builder -> builder
                                                      .argType(Target.class, new TargetArgument(jda))
                                                      .argType(Name.class, new UserArgument(jda).map(Name.class, user -> new Name(user.getId()))),
                new Point());

        imperat.dispatchText(message("!point user:" + LEFT + " " + OTHER));

        assertThat(nextCall().received()).isEqualTo("point " + LEFT + " " + OTHER);
        assertThat(lookups).containsExactlyInAnyOrder(LEFT, OTHER);
    }

    @Test
    void aDefaultUserIsLookedUp() throws Exception {
        answer(OTHER);

        textCommands(new Owner()).dispatchText(message("!owner"));

        Call call = nextCall();
        assertThat(call.received()).isEqualTo("owner " + OTHER);
        assertThat(call.thread()).isNotSameAs(Thread.currentThread());
    }

    @Test
    void aDefaultUserThatIsKnownNeedsNoOtherThread() {
        textCommands(new CachedOwner()).dispatchText(message("!cachedowner"));

        assertThat(calls).containsExactly(new Call("cachedowner " + CACHED, Thread.currentThread()));
    }

    @Test
    void aDefaultOfATypeThatDelegatesToTheUserTypeIsLookedUp() throws Exception {
        var imperat = textCommands(builder -> builder.argType(Target.class, new TargetArgument(jda)), new Aim());

        for (String command : List.of("fixed", "flag", "list", "provided", "providedlist")) {
            long start = System.nanoTime();
            imperat.dispatchText(message("!aim " + command));

            assertThat(System.nanoTime() - start).as(command).isLessThan(TimeUnit.SECONDS.toNanos(4));
            assertThat(lookups).as(command).containsExactly(OTHER);
            assertThat(calls).as(command).isEmpty();
            answer(OTHER);
            assertThat(nextCall().received()).isEqualTo(command + " " + OTHER);
            lookups.clear();
            pending.clear();
        }
    }

    @Test
    void aDefaultUserOfATypeWithItsOwnDefaultIsLookedUp() throws Exception {
        answer(OTHER);
        var imperat = textCommands(builder -> builder.argType(Target.class, new TargetArgument(jda) {
            @Override
            public DefaultValueProvider getDefaultValueProvider() {
                return DefaultValueProvider.of("user:" + OTHER);
            }
        }), new Look());

        imperat.dispatchText(message("!look"));

        Call call = nextCall();
        assertThat(call.received()).isEqualTo("look " + OTHER);
        assertThat(call.thread()).isNotSameAs(Thread.currentThread());
    }

    /** Defaults that can have no user are not read one more time. */
    @Test
    void otherDefaultsAreReadOnce() {
        var parsed = new AtomicInteger();
        var arenas = new SimpleArgumentType<JdaCommandSource, Arena>() {
            @Override
            public Arena parse(@NotNull CommandContext<JdaCommandSource> context, @NotNull Argument<JdaCommandSource> argument,
                    @NotNull String input) {
                parsed.incrementAndGet();
                return new Arena(input);
            }
        };
        NextTicket.LAST.set(0);
        var imperat = textCommands(builder -> builder.argType(Arena.class, arenas), new Ticket());

        imperat.dispatchText(message("!ticket"));
        imperat.dispatchText(message("!ticket"));

        assertThat(calls).containsExactly(
                new Call("ticket 1 [1] lobby", Thread.currentThread()), new Call("ticket 2 [2] lobby", Thread.currentThread()));
        assertThat(parsed).hasValue(2);
    }

    @Test
    void theHandlerStillGetsAFutureUserRightAway() throws Exception {
        textCommands(new Later()).dispatchText(message("!later " + LEFT));

        assertThat(calls.poll()).isEqualTo(new Call("later", Thread.currentThread()));
        answer(LEFT);
        assertThat(nextCall().received()).isEqualTo("later " + LEFT);
        assertThat(answers).isEmpty();
    }

    @Test
    void anUnknownFutureUserIsReportedOnce() throws Exception {
        pending.put(LEFT, CompletableFuture.failedFuture(new IllegalStateException("10013: Unknown User")));

        textCommands(new Later()).dispatchText(message("!later " + LEFT));

        assertThat(nextAnswer()).contains("Unknown user: " + LEFT);
        assertThat(answers.poll(200, TimeUnit.MILLISECONDS)).isNull();
        assertThat(lookups).containsExactly(LEFT);
    }

    @Test
    void aDefaultThatNamesAnotherUserEachTimeDoesNotGoOnForever() throws Exception {
        for (long id = OTHER; id < OTHER + 50; id++) {
            answer(id);
        }

        textCommands(new Winner()).dispatchText(message("!winner"));

        assertThat(nextCall().received()).startsWith("winner ");
        assertThat(lookups).hasSizeLessThan(10);
    }

    // ---------------------------------------------------------------- slash commands

    @Test
    void anIdInASlashOptionDoesNotHoldTheEventThread() throws Exception {
        var invoker = new SlashInvoker(JdaImperat.builder(jda)).register("staff", new Staff());

        invoker.invoke(slash(), "staff add", Map.<String, OptionMapping>of("note", text("new"), "users", text(LEFT + " " + OTHER)));

        assertThat(calls).isEmpty();
        answer(LEFT);
        answer(OTHER);
        assertThat(nextCall().received()).isEqualTo("staff add " + List.of(LEFT, OTHER) + " new");
    }

    @Test
    void anIdInAnotherSlashOptionIsNotLookedUp() {
        var invoker = new SlashInvoker(JdaImperat.builder(jda)).register("staff", new Staff());

        invoker.invoke(slash(), "staff add",
                Map.<String, OptionMapping>of("users", text(String.valueOf(CACHED)), "note", text("see " + LEFT)));

        assertThat(calls).containsExactly(new Call("staff add " + List.of(CACHED) + " see " + LEFT, Thread.currentThread()));
        assertThat(lookups).isEmpty();
    }

    // ---------------------------------------------------------------- outside a listener

    @Test
    void aCommandTheBotRunsItselfStillFindsTheUser() {
        answer(LEFT);
        var imperat = textCommands(new Ban());

        imperat.execute(JdaCommandSource.ofMessage(message("!x"), "ban", "ban", null), "ban " + LEFT);

        assertThat(calls).containsExactly(new Call("ban " + LEFT + " null", Thread.currentThread()));
    }

    // ---------------------------------------------------------------- helpers

    private JdaImperat<JdaCommandSource> textCommands(Object... commands) {
        return textCommands(builder -> builder, commands);
    }

    private JdaImperat<JdaCommandSource> textCommands(
            UnaryOperator<JdaConfigBuilder<JdaCommandSource>> settings, Object... commands
    ) {
        JdaImperat<JdaCommandSource> imperat = settings.apply(JdaImperat.builder(jda))
                                                       .textCommands(JdaTextCommands.builder().typing(false).build())
                                                       .build();
        imperat.registerCommands(commands);
        return imperat;
    }

    private static JdaConfigBuilder<JdaCommandSource> failingPermissionCheck(
            JdaConfigBuilder<JdaCommandSource> builder, BooleanSupplier fails
    ) {
        return builder
                       .permissionChecker((source, permission) -> {
                           if ("secret".equals(permission) && fails.getAsBoolean()) {
                               throw new IllegalStateException("db down");
                           }
                           return true;
                       })
                       .exceptionHandler(IllegalStateException.class,
                               (failure, context) -> context.source().error("handled " + failure.getMessage()));
    }

    private static User user(long id) {
        User user = mock(User.class);
        when(user.getIdLong()).thenReturn(id);
        when(user.getId()).thenReturn(String.valueOf(id));
        return user;
    }

    /** Discord answers the lookup, whether it was asked already or not. */
    private void answer(long id) {
        User user = user(id);
        pending.computeIfAbsent(id, missing -> new CompletableFuture<>()).complete(user);
    }

    private Call nextCall() throws InterruptedException {
        Call call = calls.poll(4, TimeUnit.SECONDS);
        assertThat(call).as("the handler ran").isNotNull();
        return call;
    }

    private String nextAnswer() throws InterruptedException {
        String answer = answers.poll(7, TimeUnit.SECONDS);
        assertThat(answer).as("the member got an answer").isNotNull();
        return answer;
    }

    private void ran(String received) {
        calls.add(new Call(received, Thread.currentThread()));
    }

    private MessageReceivedEvent message(String content) {
        MessageReceivedEvent event = mock(MessageReceivedEvent.class, RETURNS_DEEP_STUBS);
        User mentioned = user(MENTIONED);
        when(event.getJDA()).thenReturn(jda);
        when(event.getMessage().getContentRaw()).thenReturn(content);
        when(event.getMessage().getMentions().getUsers()).thenReturn(List.of(mentioned));
        when(event.getAuthor().getId()).thenReturn("7");
        when(event.isFromGuild()).thenReturn(true);
        var reply = event.getMessage().reply(mock(MessageCreateData.class));
        when(event.getMessage().reply(any(MessageCreateData.class))).thenAnswer(call -> {
            answers.add(call.<MessageCreateData>getArgument(0).getContent());
            return reply;
        });
        return event;
    }

    private SlashCommandInteractionEvent slash() {
        SlashCommandInteractionEvent event = mock(SlashCommandInteractionEvent.class, RETURNS_DEEP_STUBS);
        when(event.getJDA()).thenReturn(jda);
        return event;
    }

    // ---------------------------------------------------------------- commands

    @RootCommand("ban")
    public final class Ban {

        @Execute
        public void ban(JdaCommandSource source, @Named("target") User target,
                @Named("reason") @studio.mevera.imperat.annotations.types.Optional @Greedy String reason) {
            ran("ban " + target.getId() + " " + reason);
        }
    }

    @RootCommand("purge")
    public final class Purge {

        @Execute
        public void purge(JdaCommandSource source, @Named("after") long after) {
            ran("purge " + after);
        }
    }

    @RootCommand("secret")
    @Permission("secret")
    public final class Secret {

        @Execute
        public void secret(JdaCommandSource source, @Named("target") User target) {
            ran("secret");
        }
    }

    @RootCommand("secretowner")
    @Permission("secret")
    public final class SecretOwner {

        @Execute
        public void secret(JdaCommandSource source, @Named("target") @Default("100000000000000002") User target) {
            ran("secretowner");
        }
    }

    @RootCommand("many")
    public final class Many {

        @Execute
        public void many(JdaCommandSource source, @Named("users") List<User> users) {
            ran("many " + users.stream().map(User::getIdLong).toList());
        }
    }

    @RootCommand("profile")
    public final class Profile {

        @Execute
        public void profile(JdaCommandSource source,
                @Named("target") @studio.mevera.imperat.annotations.types.Optional Optional<User> target) {
            ran("profile " + (target == null ? "nobody" : target.map(User::getId).orElse("nobody")));
        }
    }

    @RootCommand("find")
    public final class Find {

        @Execute
        public void find(JdaCommandSource source, @Named("query") Either<User, String> query) {
            ran("find " + (query.getPrimary().map(user -> "user " + user.getId()).orElseGet(() -> "text " + query.getFallback().orElseThrow())));
        }
    }

    @RootCommand("log")
    public final class Log {

        @Execute
        public void log(JdaCommandSource source, @Named("text") String text, @Flag("by") User by) {
            ran("log " + text + " by " + (by == null ? null : by.getId()));
        }
    }

    @RootCommand("owner")
    public final class Owner {

        @Execute
        public void owner(JdaCommandSource source, @Named("target") @Default("100000000000000002") User target) {
            ran("owner " + target.getId());
        }
    }

    @RootCommand("cachedowner")
    public final class CachedOwner {

        @Execute
        public void owner(JdaCommandSource source, @Named("target") @Default("100000000000000003") User target) {
            ran("cachedowner " + target.getId());
        }
    }

    @RootCommand("aim")
    public final class Aim {

        @SubCommand("fixed")
        public void fixed(JdaCommandSource source, @Named("t") @Default("user:100000000000000002") Target target) {
            ran("fixed " + target.user().getId());
        }

        @SubCommand("flag")
        public void flag(JdaCommandSource source, @Flag("at") @Default("user:100000000000000002") Target target) {
            ran("flag " + target.user().getId());
        }

        @SubCommand("list")
        public void list(JdaCommandSource source, @Named("t") @Default("user:100000000000000002") List<Target> targets) {
            ran("list " + targets.get(0).user().getId());
        }

        @SubCommand("provided")
        public void provided(JdaCommandSource source, @Named("t") @DefaultProvider(OtherTarget.class) Target target) {
            ran("provided " + target.user().getId());
        }

        @SubCommand("providedlist")
        public void providedList(JdaCommandSource source, @Named("t") @DefaultProvider(OtherTarget.class) List<Target> targets) {
            ran("providedlist " + targets.get(0).user().getId());
        }
    }

    public static final class OtherTarget implements DefaultValueProvider {

        @Override
        public <S extends CommandSource> String provide(ExecutionContext<S> context, Argument<S> parameter) {
            return "user:" + OTHER;
        }
    }

    @RootCommand("look")
    public final class Look {

        @Execute
        public void look(JdaCommandSource source, @Named("t") @studio.mevera.imperat.annotations.types.Optional Target target) {
            ran("look " + target.user().getId());
        }
    }

    @RootCommand("ticket")
    public final class Ticket {

        @Execute
        public void ticket(JdaCommandSource source, @Named("number") @DefaultProvider(NextTicket.class) int number,
                @Flag("numbers") @DefaultProvider(SameTicket.class) List<Integer> numbers, @Flag("arena") @Default("lobby") Arena arena) {
            ran("ticket " + number + " " + numbers + " " + arena.name());
        }
    }

    public static final class NextTicket implements DefaultValueProvider {

        static final AtomicInteger LAST = new AtomicInteger();

        @Override
        public <S extends CommandSource> String provide(ExecutionContext<S> context, Argument<S> parameter) {
            return String.valueOf(LAST.incrementAndGet());
        }
    }

    public static final class SameTicket implements DefaultValueProvider {

        @Override
        public <S extends CommandSource> String provide(ExecutionContext<S> context, Argument<S> parameter) {
            return NextTicket.LAST.toString();
        }
    }

    @RootCommand("winner")
    public final class Winner {

        @Execute
        public void winner(JdaCommandSource source, @Named("user") @DefaultProvider(NextUser.class) User user) {
            ran("winner " + user.getId());
        }
    }

    public static final class NextUser implements DefaultValueProvider {

        private final AtomicLong next = new AtomicLong(OTHER);

        @Override
        public <S extends CommandSource> String provide(ExecutionContext<S> context, Argument<S> parameter) {
            return String.valueOf(next.getAndIncrement());
        }
    }

    @RootCommand("later")
    public final class Later {

        @Execute
        public void later(JdaCommandSource source, @Named("target") CompletableFuture<User> target) {
            ran("later");
            target.thenAccept(user -> ran("later " + user.getId()));
        }
    }

    @RootCommand("staff")
    public final class Staff {

        @SubCommand("add")
        public void add(JdaCommandSource source, @Named("note") String note, @Named("users") List<User> users) {
            ran("staff add " + users.stream().map(User::getIdLong).toList() + " " + note);
        }
    }

    @RootCommand("point")
    public final class Point {

        @Execute
        public void point(JdaCommandSource source, @Named("target") Target target, @Named("name") Name name) {
            ran("point " + target.user().getId() + " " + name.id());
        }
    }

    record Target(User user) {

    }

    record Name(String id) {

    }

    record Arena(String name) {

    }

    /** Nothing tells from the outside that this type asks for a user. */
    static class TargetArgument extends SimpleArgumentType<JdaCommandSource, Target> {

        private final UserArgument users;

        TargetArgument(JDA jda) {
            this.users = new UserArgument(jda);
        }

        @Override
        public Target parse(@NotNull CommandContext<JdaCommandSource> context, @NotNull Argument<JdaCommandSource> argument,
                @NotNull String input) throws CommandException {
            return new Target(users.parse(context, argument, input.substring("user:".length())));
        }
    }
}
