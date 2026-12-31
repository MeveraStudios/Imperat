package studio.mevera.imperat;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Async;
import studio.mevera.imperat.annotations.types.Cooldown;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.InheritedArg;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.Processor;
import studio.mevera.imperat.annotations.types.Range;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.events.types.CommandPostProcessEvent;
import studio.mevera.imperat.events.types.CommandPreProcessEvent;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.exception.InvalidSyntaxException;
import studio.mevera.imperat.exception.PermissionDeniedException;
import studio.mevera.imperat.exception.ResponseException;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static studio.mevera.imperat.SlashInvoker.bool;
import static studio.mevera.imperat.SlashInvoker.integer;
import static studio.mevera.imperat.SlashInvoker.text;

/** Every option value reaches the parameter whose name it carries. */
@DisplayName("Slash command invocation")
final class SlashCommandInvocationTest {

    private final List<String> calls = new CopyOnWriteArrayList<>();

    // ---------------------------------------------------------------- skipped options

    @Test
    void aSkippedOptionalDoesNotShiftTheNextValue() {
        new SlashInvoker().register("give", new Give()).invoke("give", Map.of("second", integer(7)));

        assertThat(calls).containsExactly("first=null second=7");
    }

    @Test
    void skippedOptionalsTakeTheirDefaultsAmongFlags() {
        var ban = new SlashInvoker().register("ban", new Ban());

        ban.invoke("ban", Map.of("target", text("bob"), "note", text("a note")));
        ban.invoke("ban", Map.of("target", text("bob"), "note", text("x"), "silent", bool(true), "reason", text("-days 3")));
        ban.invoke("ban", Map.of("target", text("bob"), "days", integer(-5), "silent", bool(false)));

        assertThat(calls).containsExactly(
                "bob days=3 note=a note silent=false reason=null",
                "bob days=3 note=x silent=true reason=-days 3",
                "bob days=-5 note=null silent=false reason=null");
    }

    // ---------------------------------------------------------------- the characters of a value

    @Test
    void aValueWithSpacesStaysWhole() {
        new SlashInvoker().register("note", new Note()).invoke("note", Map.of("title", text("hello world"), "body", text("x")));

        assertThat(calls).containsExactly("[hello world][x]");
    }

    @Test
    void valuesThatLookLikeCommandSyntaxStayText() {
        var note = new SlashInvoker().register("note", new Note());

        note.invoke("note", Map.of("title", text("\"a\" 'b'"), "body", text("\"quoted\"")));
        note.invoke("note", Map.of("title", text("-pinned"), "body", text("--pinned x")));
        note.invoke("note", Map.of("title", text("-5"), "body", text("")));

        assertThat(calls).containsExactly("[\"a\" 'b'][\"quoted\"]", "[-pinned][--pinned x]", "[-5][]");
    }

    @Test
    void aGreedyValueIsPassedOnUnchanged() {
        String message = "  two  spaces \"quoted text\" -loud 'x' \\ ";

        new SlashInvoker().register("say", new Say()).invoke("say", Map.of("message", text(message)));

        assertThat(calls).containsExactly("[" + message + "] loud=false");
    }

    @Test
    void aTypeOfSeveralTokensReadsThemFromOneOption() {
        var tp = new SlashInvoker(JdaImperat.builder(SlashInvoker.jda()).argType(Position.class, new PositionArgument()))
                         .register("tp", new Teleport());

        tp.invoke("tp", Map.of("to", text("1 -2  3"), "world", text("the nether")));

        assertThat(calls).containsExactly("1/-2/3 in the nether");
    }

    @Test
    void aTypeReadingTheTokensItselfReportsItsOwnErrors() {
        var pay = new SlashInvoker(JdaImperat.builder(SlashInvoker.jda())
                                           .argType(Money.class, new MoneyArgument())
                                           .exceptionHandler(InvalidSyntaxException.class, (error, ctx) -> calls.add(
                                                   "invalid " + error.getInvalidUsage()))
                                           .exceptionHandler(CommandException.class, (error, ctx) -> calls.add(error.getMessage())))
                          .register("money", new Wallet());

        pay.invoke("money", Map.of("amount", text("5 usd")));
        pay.invoke("money", Map.of("amount", text("5")));
        pay.invoke("money", Map.of("amount", text("5 foo")));
        pay.invoke("money", Map.of("amount", text("5 usd more")));

        assertThat(calls).containsExactly("5 usd", "5 coins", "unknown unit 'foo'", "invalid /money 5 usd more");
    }

    @Test
    void spacesAroundAValueDoNotBelongToATypeThatIsNoText() {
        new SlashInvoker().register("mode", new Mode()).invoke("mode", Map.of("mode", text("SURVIVAL "), "note", text(" a ")));

        assertThat(calls).containsExactly("SURVIVAL [ a ]");
    }

    // ---------------------------------------------------------------- parsing only once

    @Test
    void aFailingFutureReportsItsErrorOnce() {
        var pay = new SlashInvoker(JdaImperat.builder(SlashInvoker.jda())
                                           .argType(Account.class, new AccountArgument())
                                           .exceptionHandler(CommandException.class, (error, ctx) -> calls.add(error.getMessage())))
                          .register("pay", new Pay());

        pay.invoke("pay", Map.of("a", text("1"), "b", text("2"), "from", text("bad")));
        assertThat(calls).containsExactly("parse bad", "no such account", "pay 1 2 from null via null");
        calls.clear();

        pay.invoke("pay", Map.of("a", text("1"), "b", text("2"), "via", text("bad")));
        assertThat(calls).containsExactly("parse bad", "no such account", "pay 1 2 from null via null");
    }

    // ---------------------------------------------------------------- flags

    @Test
    void theRawInputOfASwitchIsTheSwitch() {
        new SlashInvoker().register("quiet", new Quiet()).invoke("quiet", Map.of("silent", bool(true), "reason", text("a b")));

        assertThat(calls).containsExactly("-silent -silent", "a b");
    }

    // ---------------------------------------------------------------- subcommands

    @Test
    void aSubcommandNameMayContainHyphens() {
        var home = new SlashInvoker().register("home", new Home());

        home.invoke("home set-home", Map.of("name", text("my base")));
        home.invoke("home old-homes delete-all", Map.of("world", text("nether")));

        assertThat(calls).containsExactly("set my base", "delete nether");
    }

    @Test
    void deeperSubcommandsKeepTheirRealPath() {
        new SlashInvoker().register("home", new Home()).invoke("home old-homes archive-by-year", Map.of("year", integer(2020)));

        assertThat(calls).containsExactly("archive 2020");
    }

    @Test
    void aSubcommandAttachedToAnArgumentGetsBothValues() {
        new SlashInvoker().register("rank", new Rank()).invoke("rank set", Map.of("rank", text("Vice Admin"), "player", text("bob")));

        assertThat(calls).containsExactly("Vice Admin -> bob");
    }

    @Test
    void parameterNamesAreMatchedWhateverTheirCase() {
        new SlashInvoker().register("greet", new Greet()).invoke("greet", Map.of("playername", text("Bob B")));

        assertThat(calls).containsExactly("hi Bob B");
    }

    // ---------------------------------------------------------------- overloads

    @Test
    void theSuppliedOptionsSelectTheOverload() {
        var find = new SlashInvoker();
        find.register(findCommand(find));

        find.invoke("find", Map.of("name", text("a b")));
        find.invoke("find", Map.of("id", integer(4)));
        find.invoke("find", Map.of("id", integer(4), "page", integer(2)));

        assertThat(calls).containsExactly("name=a b", "id=4 page=null", "id=4 page=2");
    }

    private Command<JdaCommandSource> findCommand(SlashInvoker invoker) {
        return Command.create(invoker.imperat(), "find")
                       .pathway(CommandPathway.<JdaCommandSource>builder()
                                        .arguments(Argument.requiredText("name"))
                                        .execute((source, ctx) -> calls.add("name=" + ctx.getArgument("name"))))
                       .pathway(CommandPathway.<JdaCommandSource>builder()
                                        .arguments(Argument.requiredInt("id"), Argument.optionalInt("page"))
                                        .execute((source, ctx) -> calls.add(
                                                "id=" + ctx.getArgument("id") + " page=" + ctx.getArgument("page"))))
                       .build();
    }

    @Test
    void optionsNoOverloadTakesTogetherAreAnInvalidSyntax() {
        var find = new SlashInvoker(JdaImperat.builder(SlashInvoker.jda())
                                            .exceptionHandler(InvalidSyntaxException.class, (error, ctx) -> calls.add(
                                                    "invalid " + error.getInvalidUsage())));
        find.register(findCommand(find));

        find.invoke("find", Map.of("name", text("a b"), "id", integer(4)));

        assertThat(calls).containsExactly("invalid /find a b 4");
    }

    @Test
    void anOptionMayBeAFlagInOneOverloadAndAnArgumentInAnother() {
        var invoker = new SlashInvoker();
        invoker.register(Command.create(invoker.imperat(), "light")
                                 .pathway(CommandPathway.<JdaCommandSource>builder()
                                                  .arguments(Argument.requiredInt("level"))
                                                  .withFlags(Argument.<JdaCommandSource>flagSwitch("on"))
                                                  .execute((source, ctx) -> calls.add(
                                                          "level=" + ctx.getArgument("level") + " on=" + ctx.getFlagValue("on"))))
                                 .pathway(CommandPathway.<JdaCommandSource>builder()
                                                  .arguments(Argument.requiredText("room"), Argument.requiredBoolean("on"))
                                                  .execute((source, ctx) -> calls.add(
                                                          "room=" + ctx.getArgument("room") + " on=" + ctx.getArgument("on"))))
                                 .build());

        invoker.invoke("light", Map.of("level", integer(3), "on", bool(true)));
        invoker.invoke("light", Map.of("level", integer(3), "on", bool(false)));
        invoker.invoke("light", Map.of("room", text("living room"), "on", bool(false)));

        assertThat(calls).containsExactly("level=3 on=true", "level=3 on=false", "room=living room on=false");
    }

    // ---------------------------------------------------------------- everything else an execution does

    @Test
    void allStagesOfAnExecutionStillRun() {
        var invoker = new SlashInvoker().register("audit", new Audit());
        invoker.imperat().listen(CommandPreProcessEvent.class, event -> calls.add("pre event"));
        invoker.imperat().listen(CommandPostProcessEvent.class, event -> calls.add("post event"));

        invoker.invoke("audit", Map.of("limit", integer(5)));

        assertThat(calls).containsExactly("pre 5", "pre event", "post 5", "post event", "ran null 5");
    }

    @Test
    void argumentPermissionsAndValidatorsAreChecked() {
        var invoker = new SlashInvoker(JdaImperat.builder(SlashInvoker.jda())
                                               .permissionChecker((source, permission) -> !"audit.user".equals(permission))
                                               .exceptionHandler(PermissionDeniedException.class, (error, ctx) -> calls.add("denied"))
                                               .exceptionHandler(ResponseException.class, (error, ctx) -> calls.add("rejected")))
                              .register("audit", new Audit());

        invoker.invoke("audit", Map.of("limit", integer(50)));
        invoker.invoke("audit", Map.of("user", text("bob")));

        assertThat(calls).containsExactly("pre 50", "rejected", "pre bob", "denied");
    }

    @Test
    void cooldownsAndAsyncExecutionStillApply() throws InterruptedException {
        var invoker = new SlashInvoker(JdaImperat.builder(SlashInvoker.jda())
                                               .exceptionHandler(ResponseException.class, (error, ctx) -> calls.add("cooling down")))
                              .register("slow", new Slow());

        invoker.invoke("slow", Map.of("times", integer(2)));
        awaitCalls(1);
        invoker.invoke("slow", Map.of("times", integer(2)));
        awaitCalls(2);

        assertThat(calls).containsExactly("null 2 async=true", "cooling down");
    }

    private void awaitCalls(int count) throws InterruptedException {
        var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (calls.size() < count && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
    }

    // ---------------------------------------------------------------- commands

    @RootCommand("give")
    public final class Give {

        @Execute
        public void give(
                JdaCommandSource source,
                @Named("first") @Optional String first,
                @Named("second") @Optional Integer second
        ) {
            calls.add("first=" + first + " second=" + second);
        }
    }

    @RootCommand("ban")
    public final class Ban {

        @Execute
        public void ban(
                JdaCommandSource source,
                @Named("target") String target,
                @Named("days") @Default("3") Integer days,
                @Named("note") @Optional String note,
                @Switch({"silent", "s"}) boolean silent,
                @Flag({"reason", "r"}) String reason
        ) {
            calls.add(target + " days=" + days + " note=" + note + " silent=" + silent + " reason=" + reason);
        }
    }

    @RootCommand("note")
    public final class Note {

        @Execute
        public void note(
                JdaCommandSource source,
                @Named("title") String title,
                @Named("body") String body,
                @Switch("pinned") boolean pinned
        ) {
            calls.add("[" + title + "][" + body + "]" + (pinned ? " pinned" : ""));
        }
    }

    @RootCommand("say")
    public final class Say {

        @Execute
        public void say(JdaCommandSource source, @Named("message") @Greedy String message, @Switch("loud") boolean loud) {
            calls.add("[" + message + "] loud=" + loud);
        }
    }

    record Position(int x, int y, int z) {

    }

    static final class PositionArgument extends SimpleArgumentType<JdaCommandSource, Position> {

        PositionArgument() {
            super(3);
        }

        @Override
        public Position parse(
                @NotNull CommandContext<JdaCommandSource> context,
                @NotNull Argument<JdaCommandSource> argument,
                @NotNull String input
        ) {
            String[] parts = input.split(" ");
            return new Position(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
        }
    }

    @RootCommand("tp")
    public final class Teleport {

        @Execute
        public void teleport(JdaCommandSource source, @Named("to") Position to, @Named("world") String world) {
            calls.add(to.x() + "/" + to.y() + "/" + to.z() + " in " + world);
        }
    }

    record Money(int amount, String unit) {

    }

    /** Reads a number, then a unit if there is one. */
    static final class MoneyArgument extends ArgumentType<JdaCommandSource, Money> {

        @Override
        public Money parse(
                @NotNull CommandContext<JdaCommandSource> context,
                @NotNull Argument<JdaCommandSource> argument,
                @NotNull Cursor<JdaCommandSource> cursor
        ) throws CommandException {
            String amount = cursor.next();
            if (!amount.matches("\\d+")) {
                throw new CommandException("not a number: '" + amount + "'");
            }
            String unit = cursor.nextOrNull();
            if (unit != null && !unit.equals("usd")) {
                throw new CommandException("unknown unit '" + unit + "'");
            }
            return new Money(Integer.parseInt(amount), unit == null ? "coins" : unit);
        }
    }

    @RootCommand("money")
    public final class Wallet {

        @Execute
        public void add(JdaCommandSource source, @Named("amount") Money amount) {
            calls.add(amount.amount() + " " + amount.unit());
        }
    }

    enum GameMode {
        SURVIVAL, CREATIVE
    }

    @RootCommand("mode")
    public final class Mode {

        @Execute
        public void mode(JdaCommandSource source, @Named("mode") GameMode mode, @Named("note") String note) {
            calls.add(mode + " [" + note + "]");
        }
    }

    record Account(String owner) {

    }

    final class AccountArgument extends SimpleArgumentType<JdaCommandSource, Account> {

        @Override
        public Account parse(
                @NotNull CommandContext<JdaCommandSource> context,
                @NotNull Argument<JdaCommandSource> argument,
                @NotNull String input
        ) throws CommandException {
            calls.add("parse " + input);
            if (input.equals("bad")) {
                throw new CommandException("no such account");
            }
            return new Account(input);
        }
    }

    @RootCommand("pay")
    public final class Pay {

        @Execute
        public void pay(
                JdaCommandSource source,
                @Named("a") String a,
                @Named("b") String b,
                @Named("from") @Optional CompletableFuture<Account> from,
                @Flag("via") CompletableFuture<Account> via
        ) {
            calls.add("pay " + a + " " + b + " from " + accountOf(from) + " via " + accountOf(via));
        }

        private Account accountOf(CompletableFuture<Account> future) {
            return future == null ? null : future.handle((account, error) -> account).join();
        }
    }

    @RootCommand("quiet")
    public final class Quiet {

        @Execute
        public void quiet(
                JdaCommandSource source,
                ExecutionContext<JdaCommandSource> context,
                @Switch("silent") boolean silent,
                @Flag("reason") String reason
        ) {
            var flag = context.getFlag("silent").orElseThrow();
            calls.add(flag.getFlagRawInput() + " " + flag.getArgumentRawInput());
            calls.add(context.getFlag("reason").orElseThrow().getArgumentRawInput());
        }
    }

    @RootCommand("home")
    public final class Home {

        @SubCommand("set-home")
        public void set(JdaCommandSource source, @Named("name") String name) {
            calls.add("set " + name);
        }

        @SubCommand("old-homes")
        public final class OldHomes {

            @SubCommand("delete-all")
            public void delete(JdaCommandSource source, @Named("world") String world) {
                calls.add("delete " + world);
            }

            @SubCommand("archive")
            public final class Archive {

                @SubCommand("by-year")
                public void byYear(JdaCommandSource source, @Named("year") int year) {
                    calls.add("archive " + year);
                }
            }
        }
    }

    @RootCommand("rank")
    public final class Rank {

        @Execute
        public void info(JdaCommandSource source, @Named("rank") String rank) {
            calls.add("info " + rank);
        }

        @SubCommand(value = "set", attachTo = "<rank>")
        public void set(JdaCommandSource source, @InheritedArg @Named("rank") String rank, @Named("player") String player) {
            calls.add(rank + " -> " + player);
        }
    }

    @RootCommand("greet")
    public final class Greet {

        @Execute
        public void greet(JdaCommandSource source, @Named("playerName") String playerName) {
            calls.add("hi " + playerName);
        }
    }

    @RootCommand("audit")
    public final class Audit {

        @Processor
        public void pre(CommandContext<JdaCommandSource> context) {
            calls.add("pre " + context.arguments().join(" "));
        }

        @Processor
        public void post(ExecutionContext<JdaCommandSource> context) {
            calls.add("post " + context.getArgument("limit"));
        }

        @Execute
        public void audit(
                JdaCommandSource source,
                @Named("user") @Optional @Permission("audit.user") String user,
                @Named("limit") @Optional @Range(min = 1, max = 10) Integer limit
        ) {
            calls.add("ran " + user + " " + limit);
        }
    }

    @RootCommand("slow")
    public final class Slow {

        private final Thread caller = Thread.currentThread();

        @Execute
        @Async
        @Cooldown(value = 1, unit = TimeUnit.HOURS)
        public void slow(JdaCommandSource source, @Named("who") @Optional String who, @Named("times") @Optional Integer times) {
            calls.add(who + " " + times + " async=" + (Thread.currentThread() != caller));
        }
    }
}
