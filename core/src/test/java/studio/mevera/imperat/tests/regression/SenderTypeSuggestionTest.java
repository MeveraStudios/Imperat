package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.InheritedArg;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.providers.SourceProvider;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** Completion leaves out what only another kind of sender can run, as far as that is certain. */
class SenderTypeSuggestionTest {

    private final Sender console = new Sender(true);
    private final Sender player = new Sender(false);
    private final AtomicInteger asked = new AtomicInteger();
    private TestImperat imperat;

    /** Only players have one, and the provider says so. */
    public record Account(String owner) {
    }

    /** Only the console has one, and the provider says so. */
    public record Terminal(String name) {
    }

    /** Only players have one, but nobody says so before the command runs. */
    public record Session(String owner) {
    }

    /** Comes out of the context, where a provider cannot say for whom. */
    public record Region(String name) {
    }

    /** Has a provider that fails when it is asked for whom it is. */
    public record Broken(String owner) {
    }

    private static final class Sender extends TestCommandSource {

        private final boolean console;
        private final List<String> messages = new ArrayList<>();

        private Sender(boolean console) {
            super(System.out);
            this.console = console;
        }

        @Override
        public boolean isConsole() {
            return console;
        }

        @Override
        public void sendMsg(String msg) {
            messages.add(msg);
        }
    }

    @BeforeEach
    void setUp() {
        imperat = TestImperatConfig.builder()
                          .permissionChecker((source, permission) -> permission == null || source.hasPermission(permission))
                          .exceptionHandler(NotAPlayer.class, (error, context) -> context.source().error(error.getMessage()))
                          .sourceProvider(Account.class, SourceProvider.onlyFor(source -> !source.isConsole(), source -> {
                              asked.incrementAndGet();
                              if (source.isConsole()) {
                                  throw new NotAPlayer();
                              }
                              return new Account("Ann");
                          }))
                          .sourceProvider(Terminal.class, SourceProvider.onlyFor(TestCommandSource::isConsole, source -> new Terminal("tty")))
                          .sourceProvider(Session.class, source -> {
                              asked.incrementAndGet();
                              throw new NotAPlayer();
                          })
                          .sourceProvider(Broken.class, SourceProvider.onlyFor(source -> {
                              throw new IllegalStateException("not ready");
                          }, source -> new Broken("Ann")))
                          .contextArgumentProvider(Region.class, (context, parameter) -> {
                              asked.incrementAndGet();
                              throw new NotAPlayer();
                          })
                          .build();
    }

    private static final class NotAPlayer extends CommandException {

        private NotAPlayer() {
            super("only players");
        }
    }

    private List<String> complete(Sender sender, String line) {
        return imperat.autoComplete(sender, line).join();
    }

    @RootCommand("bank")
    public static class Bank {

        @SubCommand("pay")
        public void pay(Account account, @Named("receiver") @Suggest("Bob") String receiver) {
        }

        @SubCommand("reset")
        public void reset(TestCommandSource source) {
        }

        @SubCommand("session")
        public void session(Session session) {
        }

        @SubCommand("region")
        public void region(Region region) {
        }

        @SubCommand("broken")
        public void broken(Broken broken) {
        }

        @SubCommand("vault")
        public static class Vault {

            @SubCommand("open")
            public void open(Account account) {
            }
        }
    }

    @Test
    void onlyWhatCertainlyCannotBeUsedIsLeftOut() {
        imperat.registerCommand(new Bank());

        assertThat(complete(console, "bank ")).containsExactlyInAnyOrder("reset", "session", "region", "broken");
        assertThat(complete(player, "bank "))
                .containsExactlyInAnyOrder("pay", "reset", "session", "region", "broken", "vault");
        assertThat(complete(console, "bank pay ")).isEmpty();
        assertThat(complete(console, "bank vault ")).isEmpty();
        assertThat(complete(player, "bank pay ")).containsExactly("Bob");
    }

    @Test
    void noProviderRunsToFindOut() {
        imperat.registerCommand(new Bank());

        complete(console, "bank ");
        complete(player, "bank ");

        assertThat(asked).hasValue(0);
    }

    @Test
    void aHiddenCommandStillTellsWhyItCannotBeUsed() {
        imperat.registerCommand(new Bank());

        imperat.execute(console, "bank vault open");

        assertThat(console.messages).containsExactly("only players");
    }

    @RootCommand("gift")
    public static class Gift {

        @Execute
        public void toFriend(Account account, @Named("amount") int amount, @Named("friend") @Suggest("Bob") String friend) {
        }

        @Execute
        public void toEveryone(TestCommandSource source, @Named("amount") int amount) {
        }

        @SubCommand("history")
        public void own(Account account, @Flag("page") @Suggest("2") String page, @Optional @Greedy @Suggest("all of it") String filter) {
        }

        @SubCommand("history")
        public void everyones(TestCommandSource source, @Flag("page") @Suggest("7") String page, @Flag("server") String server) {
        }
    }

    @Test
    void oneHandlerThatTakesTheSourceIsEnough() {
        imperat.registerCommand(new Gift());

        assertThat(complete(console, "gift ")).contains("history");
        assertThat(complete(console, "gift 5 ")).isEmpty();
        assertThat(complete(player, "gift 5 ")).containsExactly("Bob");
    }

    @Test
    void optionalArgumentsAndFlagsAreThoseOfTheHandlersForTheSource() {
        imperat.registerCommand(new Gift());

        assertThat(complete(console, "gift history ")).containsExactlyInAnyOrder("-page", "-server");
        assertThat(complete(player, "gift history ")).contains("-page", "all of it");
        assertThat(complete(console, "gift history -page ")).containsExactly("7");
    }

    @RootCommand("fly")
    public static class Fly {

        @Execute
        public void fly(
                Account account,
                @Optional @Named("speed") @Suggest("fast") String speed,
                @Optional @Named("duration") @Greedy String duration,
                @Flag("boost") @Suggest("9") String boost,
                @Switch("silent") boolean silent
        ) {
        }

        @SubCommand("reload")
        public void reload(TestCommandSource source) {
        }

        /** Has an argument of the same name, but of its own. */
        @SubCommand("limit")
        public void limit(TestCommandSource source, @Optional @Named("speed") @Suggest("slow") String speed) {
        }
    }

    /** What belongs to the command itself has nothing to do with its subcommands, whoever those are for. */
    @Test
    void argumentsAndFlagsBesideSubcommandsBelongToTheirHandler() {
        imperat.registerCommand(new Fly());

        assertThat(complete(player, "fly "))
                .containsExactlyInAnyOrder("fast", "reload", "limit", "-boost", "-silent");
        assertThat(complete(console, "fly ")).containsExactlyInAnyOrder("reload", "limit");
        assertThat(complete(console, "fly f")).isEmpty();
        assertThat(complete(console, "fly -")).isEmpty();

        imperat.execute(console, "fly fast");
        assertThat(console.messages).containsExactly("only players");
    }

    @RootCommand("island")
    public static class Island {

        @Execute
        public void own(
                Account account,
                @Optional @Named("number") @Suggest("2") Integer number,
                @Optional @Named("name") @Suggest("home") String name
        ) {
        }

        @SubCommand("delete")
        public void delete(TestCommandSource source, @InheritedArg @Named("name") String name) {
        }
    }

    @RootCommand("plot")
    public static class Plot {

        @Execute
        public void own(Account account, @Optional @Named("name") @Suggest("home") String name) {
        }

        @SubCommand("delete")
        public void delete(Account account, @InheritedArg @Named("name") String name) {
        }

        @SubCommand("list")
        public void list(TestCommandSource source) {
            source.sendMsg("listed");
        }
    }

    @Test
    void aSubcommandThatInheritsTheArgumentIsAHandlerOfIt() {
        imperat.registerCommand(new Island());
        imperat.registerCommand(new Plot());

        // The number comes first, so nobody gets to the name without it.
        assertThat(complete(console, "island ")).contains("delete", "2");
        assertThat(complete(console, "plot ")).containsExactly("list");
        assertThat(complete(player, "plot ")).containsExactlyInAnyOrder("home", "delete", "list");

        // The console is not told that a name fits in here, but it is read as before.
        imperat.execute(console, "plot home list");
        assertThat(console.messages).containsExactly("listed");
    }

    @RootCommand("backup")
    public static class Backup {

        @Execute
        public void start(Terminal terminal, @Optional @Named("reason") @Suggest("update") String reason, @Switch("silent") boolean silent) {
        }

        @SubCommand("list")
        public void list(TestCommandSource source, @Switch("silent") boolean silent, @Switch("all") boolean all) {
            source.sendMsg("listed, silent: " + silent);
        }

        @SubCommand("show")
        public void show(TestCommandSource source, @Named("name") @Suggest("monday") String name, @Flag("format") @Suggest("json") String format) {
        }

        @SubCommand("drop")
        public void drop(TestCommandSource source, @Named("number") @Suggest("1") int number, @Switch("silent") boolean silent) {
        }
    }

    /** The same the other way round, and the text takes the rest of the line. */
    @RootCommand("diary")
    public static class Diary {

        @Execute
        public void write(Account account, @Optional @Greedy @Named("text") @Suggest("dear diary") String text, @Switch("silent") boolean silent) {
        }

        @SubCommand("list")
        public void list(TestCommandSource source, @Switch("silent") boolean silent, @Switch("all") boolean all) {
            source.sendMsg("listed, silent: " + silent);
        }

        @SubCommand("show")
        public void show(TestCommandSource source, @Named("name") @Suggest("monday") String name, @Flag("format") @Suggest("json") String format) {
        }

        @SubCommand("drop")
        public void drop(TestCommandSource source, @Named("number") @Suggest("1") int number, @Switch("silent") boolean silent) {
        }
    }

    /** The name of a subcommand is no value of an optional argument that the sender does not have. */
    @Test
    void behindASubcommandIsWhatBelongsToTheSubcommand() {
        imperat.registerCommand(new Backup());
        imperat.registerCommand(new Diary());

        Map.of("backup", player, "diary", console).forEach((command, sender) -> {
            assertThat(complete(sender, command + " list ")).containsExactlyInAnyOrder("-silent", "-all");
            assertThat(complete(sender, command + " list -")).containsExactlyInAnyOrder("-silent", "-all");
            assertThat(complete(sender, command + " list -silent ")).containsExactly("-all");
            assertThat(complete(sender, command + " show ")).contains("monday", "-format");
            assertThat(complete(sender, command + " show monday ")).containsExactly("-format");
            assertThat(complete(sender, command + " show monday -format ")).containsExactly("json");
            assertThat(complete(sender, command + " show monday -format=")).containsExactly("-format=json");
            assertThat(complete(sender, command + " drop 1 ")).containsExactly("-silent");
            assertThat(complete(sender, command + " drop one ")).containsExactly("-silent");
            assertThat(complete(sender, command + " lis")).containsExactly("list");
            assertThat(complete(sender, command + " other ")).doesNotContain("-all", "update", "dear diary");

            imperat.execute(sender, command + " list -silent");
            assertThat(sender.messages).containsExactly("listed, silent: true");
        });
    }

    @Test
    void whoeverHasTheOptionalArgumentGetsTheSubcommandToo() {
        imperat.registerCommand(new Backup());
        imperat.registerCommand(new Diary());

        assertThat(complete(console, "backup ")).containsExactlyInAnyOrder("update", "list", "show", "drop", "-silent");
        assertThat(complete(console, "backup list ")).containsExactlyInAnyOrder("-silent", "-all");
        assertThat(complete(console, "backup update -")).containsExactly("-silent");
        assertThat(complete(player, "diary ")).contains("dear diary", "list", "show", "drop", "-silent");
        assertThat(complete(player, "diary list ")).containsExactlyInAnyOrder("-silent", "-all");
    }

    @RootCommand("region")
    public static class Regions {

        @SubCommand("set")
        public static class Set {

            @Execute
            public void set(Terminal terminal, @Optional @Named("value") @Suggest("on") String value, @Switch("silent") boolean silent) {
            }

            @SubCommand("color")
            public void color(TestCommandSource source, @Named("color") @Suggest("red") String color, @Switch("silent") boolean silent) {
            }
        }
    }

    @Test
    void thatIsSoForTheArgumentsOfASubcommandToo() {
        imperat.registerCommand(new Regions());

        assertThat(complete(player, "region set ")).containsExactlyInAnyOrder("color", "-silent");
        assertThat(complete(player, "region set color ")).containsExactlyInAnyOrder("red", "-silent");
        assertThat(complete(player, "region set color red ")).containsExactly("-silent");
    }

    @RootCommand("export")
    public static class Export {

        @Execute
        public void all(Terminal terminal, @Switch("silent") boolean silent, @Flag("format") @Suggest("json") String format, @Switch("force") boolean force) {
        }

        @SubCommand("mine")
        public void mine(TestCommandSource source, @Switch("silent") boolean silent, @Flag("format") @Suggest("yaml") String format) {
            source.sendMsg("exported, silent: " + silent + ", format: " + format);
        }

        @SubCommand("secret")
        @Permission("export.secret")
        public void secret(TestCommandSource source, @Switch("force") boolean force) {
        }
    }

    /** Imperat takes the flags of a subcommand in front of its name as well. */
    @Test
    void aSubcommandThatHasTheFlagIsAHandlerOfIt() {
        imperat.registerCommand(new Export());

        assertThat(complete(player, "export ")).containsExactlyInAnyOrder("mine", "-silent", "-format");
        assertThat(complete(player, "export -silent ")).containsExactlyInAnyOrder("mine", "-format");
        assertThat(complete(player, "export -format ")).containsExactly("json");
        assertThat(complete(player, "export -format=")).containsExactly("-format=json");

        imperat.execute(player, "export -silent -format yaml mine");
        assertThat(player.messages).containsExactly("exported, silent: true, format: yaml");

        player.withPerm("export.secret");
        assertThat(complete(player, "export ")).contains("-force", "secret");
    }

    @RootCommand("import")
    public static class Import {

        @Execute
        public void all(Terminal terminal, @Flag("format") @Suggest("json") String format) {
        }

        @Execute
        public void own(Account account, @Named("name") @Suggest("mine") String name, @Flag("format") @Suggest("yaml") String format) {
        }

        @SubCommand("preview")
        public void preview(TestCommandSource source, @Flag("format") String format) {
        }
    }

    @Test
    void theFlagOfAHandlerForTheSourceComesBeforeThatOfAnother() {
        imperat.registerCommand(new Import());

        assertThat(complete(player, "import -format ")).containsExactly("yaml");
        assertThat(complete(console, "import -format ")).containsExactly("json");
    }

    @RootCommand("shop")
    public static class Shop {

        @SubCommand("edit")
        @Permission("shop.edit")
        public void edit(TestCommandSource source, @Named("name") String name) {
        }

        @SubCommand("edit")
        public void own(Account account) {
        }
    }

    @Test
    void theHandlerForTheSourceHasToBePermitted() {
        imperat.registerCommand(new Shop());

        assertThat(complete(player, "shop ")).containsExactly("edit");
        assertThat(complete(console, "shop ")).isEmpty();
        console.withPerm("shop.edit");
        assertThat(complete(console, "shop ")).containsExactly("edit");
    }

    @Test
    void commandsWithoutAMethodAreNeverLeftOut() {
        imperat.registerSimpleCommand(
                Command.create(imperat, "coded")
                        .subCommand(Command.create(imperat, "run")
                                            .defaultExecution((source, context) -> {
                                                throw new NotAPlayer();
                                            })
                                            .build())
                        .build());

        assertThat(complete(console, "coded ")).containsExactly("run");
        assertThat(complete(player, "coded ")).containsExactly("run");
    }

    @Test
    void aProviderIsForEveryoneUnlessItSaysOtherwise() throws CommandException {
        SourceProvider<Sender, String> anyone = source -> "view";
        assertThat(anyone.canProvide(console)).isTrue();

        SourceProvider<Sender, String> onlyForPlayers = SourceProvider.onlyFor(source -> !source.isConsole(), anyone);
        assertThat(onlyForPlayers.canProvide(console)).isFalse();
        assertThat(onlyForPlayers.canProvide(player)).isTrue();
        // It is up to the provider to refuse, so this answers as it did before.
        assertThat(onlyForPlayers.provide(console)).isEqualTo("view");
    }
}
