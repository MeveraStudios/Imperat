package studio.mevera.imperat.tests.cooldown;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import studio.mevera.imperat.annotations.types.Cooldown;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.Description;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Format;
import studio.mevera.imperat.annotations.types.InheritedArg;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Shortcut;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.ArgumentTypes;
import studio.mevera.imperat.context.NamedArgumentInput;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** The pathway of a cooldown is found again after a restart, and never mistaken for another one. */
class CooldownKeyTest {

    private final MapCooldownStorage storage = new MapCooldownStorage();
    private final TestImperat imperat = TestImperatConfig.builder().cooldownStorage(storage).build();
    private final TestCommandSource source = new TestCommandSource(System.out);

    private List<String> keysAfter(String line) {
        assertThat(imperat.execute(source, line).hasFailed()).as(line).isFalse();
        return storage.pathways();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            // The command itself, its overloads, and the names it can be called by.
            "bank            | bank",
            "BANK            | bank",
            "b               | bank",
            "b main          | bank <account:java.lang.String>",
            "bank find 5     | bank find <value:java.lang.Integer>",
            "bank find main  | bank find <value:java.lang.String>",
            // Subcommands, attached to the command and to one of its arguments.
            "bank pay 5      | bank pay <amount:java.lang.Integer> [note:java.lang.String]",
            "bank pay 5 hi   | bank pay <amount:java.lang.Integer> [note:java.lang.String]",
            "b p 5           | bank pay <amount:java.lang.Integer> [note:java.lang.String]",
            "bank info       | bank info",
            "bank main info  | bank <account:java.lang.String> info",
            "bank main i     | bank <account:java.lang.String> info",
            "bank vault open | bank vault open",
            "b v o           | bank vault open",
            "bank log x      | bank log <page:java.lang.String> --all --limit:java.lang.Integer",
            "bank log x -a   | bank log <page:java.lang.String> --all --limit:java.lang.Integer",
            // A shortcut counts as the pathway it leads to.
            "vopen           | bank vault open",
    })
    void namesThePathway(String line, String expected) {
        imperat.registerCommand(new Bank());

        assertThat(keysAfter(line)).containsExactly(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "warp set here       | warp set <name:java.lang.String>",
            "w s here            | warp set <name:java.lang.String>",
            "warp here user alex | warp <name:java.lang.String> user <member:java.lang.String>",
            "warpset here        | warp set <name:java.lang.String>",
    })
    void namesAPathwayWrittenAsSyntax(String line, String expected) {
        imperat.registerCommand(new Warp());

        assertThat(keysAfter(line)).containsExactly(expected);
    }

    @Test
    void namesAPathwayOfTheBuilder() {
        var sub = Command.<TestCommandSource>create(imperat, "Give").aliases("g")
                          .pathway(CommandPathway.<TestCommandSource>builder()
                                           .arguments(Argument.requiredText("target"), Argument.optionalInt("amount"))
                                           .cooldown(1, TimeUnit.HOURS)
                                           .execute((sender, context) -> sender.reply("ran")))
                          .build();
        // The subcommand gets its parent after its pathway was built.
        imperat.registerSimpleCommand(Command.<TestCommandSource>create(imperat, "kit").subCommand(sub).build());

        assertThat(keysAfter("kit g alex")).containsExactly("kit give <target:java.lang.String> [amount:java.lang.Integer]");
    }

    /** Input by name, like the options of a slash command, can choose between such overloads. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "all   | true | log <page:java.lang.String> --all",
            "limit | 5    | log <page:java.lang.String> --limit:java.lang.Integer",
    })
    void tellsOverloadsApartThatOnlyDifferInTheirFlags(String flag, String value, String expected) {
        var limit = Argument.<TestCommandSource, Integer>flag("limit", ArgumentTypes.numeric(Integer.class));
        Command<TestCommandSource> log = Command.<TestCommandSource>create(imperat, "log")
                                                 .pathway(page().withFlags(Argument.<TestCommandSource>flagSwitch("all")))
                                                 .pathway(page().withFlags(limit))
                                                 .build();
        imperat.registerSimpleCommand(log);
        var input = NamedArgumentInput.of(List.of(), Map.of("page", "x", flag, value), List.of("x", "-" + flag, value));

        var context = imperat.config().getContextFactory().createContext(imperat, source, log, "log", input);
        assertThat(imperat.execute(context).hasFailed()).isFalse();

        assertThat(storage.pathways()).containsExactly(expected);
    }

    private static CommandPathway.Builder<TestCommandSource> page() {
        return CommandPathway.<TestCommandSource>builder()
                       .arguments(Argument.requiredText("page"))
                       .cooldown(1, TimeUnit.HOURS)
                       .execute((sender, context) -> sender.reply("ran"));
    }

    @Test
    void onlyWhatTheSourceTypesIsPartOfTheKey() {
        imperat.registerCommand(new Before());
        var before = keysAfter("mail alex");
        storage.ends.clear();

        var updated = TestImperatConfig.builder().cooldownStorage(storage).build();
        updated.registerCommand(new After());
        updated.execute(source, "mail alex");

        assertThat(before).containsExactly("mail <target:java.lang.String>");
        assertThat(storage.pathways()).isEqualTo(before);
    }

    @Test
    void everySourceHasItsOwnKey() {
        imperat.registerCommand(new Bank());

        keysAfter("bank");

        assertThat(storage.ends.keySet()).singleElement()
                .satisfies(key -> assertThat(key.source()).isEqualTo(source.uuid()));
    }

    @Test
    void theGlobalDefaultPathwayHasOneKeyForEveryCommand() {
        var imperat = TestImperatConfig.builder()
                              .cooldownStorage(storage)
                              .globalDefaultPathwayBuilder(CommandPathway.<TestCommandSource>builder()
                                                                   .cooldown(1, TimeUnit.HOURS)
                                                                   .execute((sender, context) -> sender.reply("usage")))
                              .build();
        imperat.registerCommand(new Mute());
        imperat.registerCommand(new Unmute());

        assertThat(imperat.execute(source, "mute").hasFailed()).isFalse();
        assertThat(storage.pathways()).containsExactly("*");
        assertThat(imperat.execute(source, "unmute").hasFailed()).isTrue();
        assertThat(imperat.execute(source, "mute alex").hasFailed()).isFalse();
    }

    @RootCommand({"bank", "b"})
    public static class Bank {

        @Execute
        @Cooldown(value = 1, unit = TimeUnit.HOURS)
        public void overview(TestCommandSource source) {
        }

        @Execute
        @Cooldown(value = 1, unit = TimeUnit.HOURS)
        public void account(TestCommandSource source, @Named("account") String account) {
        }

        @SubCommand("find")
        public static class Find {

            @Execute
            @Cooldown(value = 1, unit = TimeUnit.HOURS)
            public void byNumber(TestCommandSource source, @Named("value") int value) {
            }

            @Execute
            @Cooldown(value = 1, unit = TimeUnit.HOURS)
            public void byName(TestCommandSource source, @Named("value") String value) {
            }
        }

        @SubCommand({"pay", "p"})
        @Cooldown(value = 1, unit = TimeUnit.HOURS)
        public void pay(TestCommandSource source, @Named("amount") int amount, @Named("note") @Optional String note) {
        }

        @SubCommand({"info", "i"})
        @Cooldown(value = 1, unit = TimeUnit.HOURS)
        public void info(TestCommandSource source) {
        }

        @SubCommand(value = {"info", "i"}, attachTo = "<account>")
        @Cooldown(value = 1, unit = TimeUnit.HOURS)
        public void accountInfo(TestCommandSource source, @InheritedArg("account") String account) {
        }

        @SubCommand("log")
        @Cooldown(value = 1, unit = TimeUnit.HOURS)
        public void log(
                TestCommandSource source, @Named("page") String page,
                @Flag({"limit", "l"}) @Default("10") int limit, @Switch({"all", "a"}) boolean all
        ) {
        }

        @SubCommand({"vault", "v"})
        public static class Vault {

            @SubCommand({"open", "o"})
            @Shortcut("vopen")
            @Cooldown(value = 1, unit = TimeUnit.HOURS)
            public void open(TestCommandSource source) {
            }
        }
    }

    public static class Warp {

        @PathwayCommand("warp|w set|s <name>")
        @Shortcut("warpset")
        @Cooldown(value = 1, unit = TimeUnit.HOURS)
        public void set(TestCommandSource source, @Named("name") String name) {
        }

        @PathwayCommand("warp|w <name> user <member>")
        @Cooldown(value = 1, unit = TimeUnit.HOURS)
        public void addUser(TestCommandSource source, @Named("name") String name, @Named("member") String member) {
        }
    }

    @RootCommand("mail")
    public static class Before {

        @Execute
        @Cooldown(value = 1, unit = TimeUnit.HOURS)
        public void send(TestCommandSource source, @Named("target") String target) {
        }
    }

    @RootCommand({"mail", "letter"})
    @Description("Sends a letter")
    public static class After {

        @Execute
        @Description("Sends a letter")
        @Shortcut("send")
        @Cooldown(value = 5, unit = TimeUnit.MINUTES, permission = "mail.fast")
        public void write(TestCommandSource sender, @Named("target") @Format("<player>") @Description("Who gets it") String receiver) {
        }
    }

    @RootCommand("mute")
    public static class Mute {

        @Execute
        public void mute(TestCommandSource source, @Named("target") String target) {
        }
    }

    @RootCommand("unmute")
    public static class Unmute {

        @Execute
        public void unmute(TestCommandSource source, @Named("target") String target) {
        }
    }
}
