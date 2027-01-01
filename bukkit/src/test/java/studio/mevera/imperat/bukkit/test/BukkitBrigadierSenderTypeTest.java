package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.tree.CommandNode;
import io.papermc.paper.brigadier.NullCommandSender;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BaseBrigadierManager;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.InheritedArg;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.ParseOrder;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.backend.modern.BukkitBrigadierManager;
import studio.mevera.imperat.backend.modern.ModernPaperBrigadierManager;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.ArgumentTypes;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.providers.SuggestionProvider;
import studio.mevera.imperat.responses.BukkitResponseKey;

import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Stream;

/** Nobody is offered a command that only takes another kind of sender, neither by Brigadier nor by Imperat itself. */
class BukkitBrigadierSenderTypeTest {

    private ServerMock server;
    private TestImperatPlugin plugin;
    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock player;
    private CommandSender console;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        plugin = MockBukkit.load(TestImperatPlugin.class);
        imperat = BukkitImperat.builder(plugin)
                          .sourceProvider(Account.class, source -> {
                              throw new AssertionError("asked for an account to find out who sees a command");
                          })
                          .build();
        player = server.addPlayer("Steve");
        console = server.getConsoleSender();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private CommandNode<Object> tree(Object command) {
        imperat.registerCommand(command);
        return tree(command.getClass().getAnnotation(RootCommand.class).value()[0]);
    }

    private CommandNode<Object> tree(String command) {
        return tree(command, ModernPaperBrigadierManager::new);
    }

    private CommandNode<Object> tree(
            String command,
            Function<BukkitImperat<BukkitCommandSource>, BaseBrigadierManager<BukkitCommandSource>> manager
    ) {
        return manager.apply(imperat).parseCommandIntoNode(Objects.requireNonNull(imperat.getCommand(command)));
    }

    /** The nodes directly behind {@code path} that {@code sender} gets to see. */
    private static List<String> visible(CommandNode<Object> root, CommandSender sender, String... path) {
        CommandNode<Object> node = root;
        for (String name : path) {
            node = Objects.requireNonNull(node.getChild(name), name);
        }
        return node.getChildren().stream().filter(child -> child.canUse(sender)).map(CommandNode::getName).sorted().toList();
    }

    private List<String> completions(CommandSender sender, String line) {
        return List.copyOf(new TreeSet<>(imperat.autoComplete(imperat.wrapSender(sender), line).join()));
    }

    public record Account(String owner) {
    }

    @RootCommand("party")
    public static class Party {

        @SubCommand("create")
        public void create(Player player, @Named("name") @Suggest("friends") String name) {
        }

        @SubCommand("purge")
        public void purge(ConsoleCommandSender console) {
        }

        @SubCommand("list")
        public void list(BukkitCommandSource source) {
        }

        @SubCommand("info")
        public void info(CommandSender sender) {
        }

        @SubCommand("bank")
        public void bank(Account account) {
        }
    }

    @Test
    void subcommandsOfAnotherKindOfSenderAreHidden() {
        var tree = tree(new Party());

        assertEquals(List.of("bank", "info", "list", "purge"), visible(tree, console));
        assertEquals(List.of("bank", "create", "info", "list"), visible(tree, player));
    }

    @Test
    void theLegacyPaperTreeHidesThemToo() {
        imperat.registerCommand(new Party());
        var tree = tree("party", BukkitBrigadierManager::new);

        assertEquals(List.of("arguments", "bank", "info", "list", "purge"), visible(tree, console));
        assertEquals(List.of("arguments", "bank", "create", "info", "list"), visible(tree, player));
    }

    @Test
    void imperatSuggestsTheSameSubcommands() {
        var tree = tree(new Party());

        for (CommandSender sender : List.of(console, player)) {
            assertEquals(visible(tree, sender), completions(sender, "party "));
        }
        assertEquals(List.of("friends"), completions(player, "party create "));
        assertEquals(List.of(), completions(console, "party create "));
    }

    @Test
    void aHiddenCommandStillAnswersWhyItCannotBeUsed() {
        imperat.config().getResponseRegistry().registerResponse(BukkitResponseKey.ONLY_CONSOLE, () -> "only console");
        imperat.registerCommand(new Party());

        imperat.execute(imperat.wrapSender(player), "party purge");

        assertTrue(Objects.requireNonNull(player.nextMessage()).contains("only console"));
    }

    @RootCommand("heal")
    public static class Heal {

        @Execute
        public void heal(Player player) {
        }

        @Execute
        public void heal(BukkitCommandSource source, @Named("target") @Suggest("Steve") String target) {
        }
    }

    @RootCommand("whois")
    public static class Whois {

        @SubCommand("user")
        public void number(Player player, @Named("id") int id) {
        }

        @SubCommand("user")
        public void name(ConsoleCommandSender console, @Named("id") int id, @Named("reason") String reason) {
        }

        @SubCommand("me")
        public static class Me {

            @Execute
            public void me(Player player) {
            }

            @SubCommand("help")
            public void help(BukkitCommandSource source) {
            }
        }
    }

    @Test
    void oneOverloadThatTakesTheSenderIsEnough() {
        assertEquals(List.of("target"), visible(tree(new Heal()), console));
        assertEquals(List.of("Steve"), completions(console, "heal "));

        var whois = tree(new Whois());
        for (CommandSender sender : List.of(console, player)) {
            assertEquals(List.of("me", "user"), visible(whois, sender));
            assertEquals(List.of("id"), visible(whois, sender, "user"));
            assertEquals(List.of("help"), visible(whois, sender, "me"));
            assertEquals(List.of("me", "user"), completions(sender, "whois "));
        }
        assertEquals(List.of("reason"), visible(whois, console, "user", "id"));
        assertEquals(List.of(), visible(whois, player, "user", "id"));
    }

    @RootCommand("vault")
    public static class Vault {

        @SubCommand("open")
        @Permission("vault.open")
        public void own(Player player) {
        }

        @SubCommand("open")
        @Permission("vault.open.others")
        public void other(ConsoleCommandSender console, @Named("owner") String owner) {
        }
    }

    @Test
    void thePermissionHasToBeForTheOverloadThatTakesTheSender() {
        var tree = tree(new Vault());

        player.addAttachment(plugin, "vault.open.others", true);
        assertEquals(List.of(), visible(tree, player));
        assertEquals(List.of(), completions(player, "vault "));

        player.addAttachment(plugin, "vault.open", true);
        assertEquals(List.of("open"), visible(tree, player));
        assertEquals(List.of("open"), completions(player, "vault "));
        assertEquals(List.of(), visible(tree, player, "open"));
    }

    @RootCommand("fly")
    public static class Fly {

        @Execute
        public void fly(Player player) {
        }
    }

    @RootCommand("maintenance")
    public static class Maintenance {

        @Execute
        public void start(ConsoleCommandSender console) {
        }
    }

    /** The console gets no tree. For it, a hidden root would only replace the answer by "unknown command". */
    @Test
    void aWholeCommandIsOnlyHiddenFromPlayers() {
        var fly = tree(new Fly());
        assertTrue(fly.canUse(player));
        assertTrue(fly.canUse(console));

        var maintenance = tree(new Maintenance());
        assertFalse(maintenance.canUse(player));
        assertTrue(maintenance.canUse(console));
    }

    @RootCommand("mail")
    public static class Mail {

        @SubCommand("send")
        public void fromPlayer(
                Player player,
                @Optional @Named("receiver") @Suggest("Alex") String receiver,
                @Flag("item") @Suggest("cake") String item,
                @Flag("color") @Suggest("red") String color
        ) {
        }

        @SubCommand("send")
        public void fromConsole(ConsoleCommandSender console, @Flag("color") @Suggest("red") String color) {
        }
    }

    @Test
    void optionalArgumentsAndFlagsBelongToTheirHandler() {
        imperat.registerCommand(new Mail());

        assertEquals(List.of("-color", "-item", "Alex"), completions(player, "mail send "));
        assertEquals(List.of("-color"), completions(console, "mail send "));
        assertEquals(List.of("cake"), completions(player, "mail send -item "));
        assertFalse(completions(console, "mail send -item ").contains("cake"));
        assertEquals(List.of("red"), completions(console, "mail send -color "));

        var tree = tree("mail");
        assertEquals(List.of("flag", "receiver", "switch"), visible(tree, player, "send"));
        assertEquals(List.of("flag", "switch"), visible(tree, console, "send"));
    }

    @RootCommand("note")
    public static class Note {

        @SubCommand("add")
        public void write(Player player, @Optional @Named("text") @Greedy String text, @Switch("silent") boolean silent) {
        }

        @SubCommand("add")
        public void paste(ConsoleCommandSender console, @Switch("silent") boolean silent) {
        }
    }

    /** A client only gets the text, which takes the flags along. Whoever has no text needs the flags themselves. */
    @Test
    void flagsHaveNodesForTheSenderWithoutText() {
        var tree = tree(new Note());

        assertEquals(List.of("text"), visible(tree, player, "add"));
        assertEquals(List.of("flag", "switch"), visible(tree, console, "add"));
    }

    @RootCommand("memo")
    public static class Memo {

        @SubCommand("add")
        public void write(Player player, @Optional @Named("text") @Greedy String text, @Switch("silent") boolean silent) {
        }

        @SubCommand("add")
        public void clear(Player player, @Switch("all") boolean all) {
        }
    }

    @Test
    void flagsNeedNoNodesIfEverySenderHasTheText() {
        var add = tree(new Memo()).getChild("add");

        assertEquals(List.of("text"), add.getChildren().stream().map(CommandNode::getName).toList());
    }

    public static final class Reasons implements SuggestionProvider<BukkitCommandSource> {

        private static final AtomicInteger ASKED = new AtomicInteger();

        @Override
        public List<String> provide(SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument) {
            ASKED.incrementAndGet();
            return List.of("update");
        }
    }

    @RootCommand("repair")
    public static class Repair {

        @Execute
        public void start(
                ConsoleCommandSender console,
                @Optional @Named("reason") @studio.mevera.imperat.annotations.types.SuggestionProvider(Reasons.class) String reason,
                @Flag("minutes") @Suggest("10") String minutes,
                @Switch("silent") boolean silent
        ) {
        }

        @SubCommand("status")
        public void status(BukkitCommandSource source) {
        }

        @SubCommand("stop")
        public void stop(ConsoleCommandSender console) {
        }
    }

    @Test
    void argumentsAndFlagsBesideSubcommandsBelongToTheirHandler() {
        imperat.registerCommand(new Repair());
        Reasons.ASKED.set(0);

        var tree = tree("repair");
        assertEquals(List.of("status"), visible(tree, player));
        assertEquals(List.of("flag", "reason", "status", "stop", "switch"), visible(tree, console));
        assertEquals(List.of("status"), completions(player, "repair "));
        assertEquals(List.of(), completions(player, "repair -"));
        assertEquals(0, Reasons.ASKED.get());
        assertEquals(List.of("-minutes", "-silent", "status", "stop", "update"), completions(console, "repair "));
    }

    @RootCommand("broadcast")
    public static class Broadcast {

        @Execute
        public void send(ConsoleCommandSender console, @Optional @Named("text") @Greedy String text, @Switch("silent") boolean silent) {
        }

        @SubCommand("history")
        public void history(BukkitCommandSource source) {
        }
    }

    /** Whoever has the flag has the text too, which takes it along, so the flag needs no nodes. */
    @Test
    void textBesideSubcommandsBelongsToItsHandler() {
        var tree = tree(new Broadcast());

        assertEquals(List.of("history"), visible(tree, player));
        assertEquals(List.of("history", "text"), visible(tree, console));
        assertEquals(List.of("history", "text"), tree.getChildren().stream().map(CommandNode::getName).sorted().toList());
        assertEquals(List.of("history"), completions(player, "broadcast "));
    }

    @RootCommand("announce")
    public static class Announce {

        @Execute
        public void send(ConsoleCommandSender console, @Optional @Named("text") @Greedy String text, @Switch("silent") boolean silent) {
        }

        @Execute
        public void preview(Player player, @Switch("silent") boolean silent, @Flag("color") @Suggest("red") String color) {
        }

        @SubCommand("history")
        public void history(BukkitCommandSource source) {
        }
    }

    @Test
    void flagsOfSeveralHandlersAreThereForWhoeverHasOneOfThem() {
        var tree = tree(new Announce());

        assertEquals(List.of("flag", "history", "switch"), visible(tree, player));
        assertEquals(List.of("history", "text"), visible(tree, console));
        assertEquals(List.of("-color", "-silent", "history"), completions(player, "announce "));
    }

    @RootCommand("kit")
    public static class Kit {

        @Execute
        public void own(Player player, @Optional @Named("name") @Suggest("starter") String name) {
        }

        @SubCommand("delete")
        public void delete(ConsoleCommandSender console, @InheritedArg @Named("name") String name) {
            deleted = name;
        }

        private String deleted;
    }

    @Test
    void aSubcommandThatInheritsTheArgumentIsAHandlerOfIt() {
        var kit = new Kit();
        var tree = tree(kit);

        assertEquals(List.of("delete", "name"), visible(tree, console));
        assertEquals(List.of("delete"), visible(tree, console, "name"));
        assertEquals(List.of("name"), visible(tree, player));
        assertEquals(List.of("delete", "starter"), completions(console, "kit "));

        imperat.execute(imperat.wrapSender(console), "kit starter delete");
        assertEquals("starter", kit.deleted);
    }

    @RootCommand("backup")
    public static class Backup {

        @Execute
        public void start(
                ConsoleCommandSender console,
                @Optional @Named("reason") @studio.mevera.imperat.annotations.types.SuggestionProvider(Reasons.class) String reason,
                @Switch("silent") boolean silent
        ) {
        }

        @SubCommand("list")
        public void list(BukkitCommandSource source, @Switch("silent") boolean silent, @Switch("all") boolean all) {
        }
    }

    /** For the other kind of sender, and with text that takes the rest of the line. */
    @RootCommand("diary")
    public static class Diary {

        @Execute
        public void write(
                Player player,
                @Optional @Greedy @Named("text") @studio.mevera.imperat.annotations.types.SuggestionProvider(Reasons.class) String text,
                @Switch("silent") boolean silent
        ) {
        }

        @SubCommand("list")
        public void list(BukkitCommandSource source, @Switch("silent") boolean silent, @Switch("all") boolean all) {
        }
    }

    @Test
    void flagsBehindASubcommandStayForWhoeverLacksTheArgumentBesideIt() {
        for (Object command : List.of(new Backup(), new Diary())) {
            CommandSender sender = command instanceof Backup ? player : console;
            var tree = tree(command);
            String list = tree.getName() + " list ";

            assertEquals(List.of("flag", "switch"), visible(tree, sender, "list"));
            for (String line : List.of(list, list + "-")) {
                assertEquals(List.of("-all", "-silent"), completions(sender, line));
                assertEquals(List.of("-all", "-silent"), serverCompletions(tree, sender, line));
            }
            assertEquals(List.of("-all"), serverCompletions(tree, sender, list + "-silent "));
        }
    }

    /** The server completes a line with every node of its tree, whether the sender may use the node or not. */
    @Test
    void theServerDoesNotCompleteHiddenArguments() {
        Reasons.ASKED.set(0);
        var backup = tree(new Backup());
        var diary = tree(new Diary());
        var mail = tree(new Mail());

        assertEquals(List.of("-silent", "list"), serverCompletions(backup, player, "backup "));
        assertFalse(serverCompletions(diary, console, "diary ").contains("update"));
        assertEquals(List.of("-color"), serverCompletions(mail, console, "mail send "));
        assertEquals(0, Reasons.ASKED.get());

        assertEquals(List.of("-silent", "list", "update"), serverCompletions(backup, console, "backup "));
        assertTrue(serverCompletions(diary, player, "diary ").contains("update"));
    }

    private static List<String> serverCompletions(CommandNode<Object> root, CommandSender sender, String line) {
        CommandDispatcher<Object> dispatcher = new CommandDispatcher<>();
        dispatcher.getRoot().addChild(root);
        return dispatcher.getCompletionSuggestions(dispatcher.parse(line, sender)).join()
                       .getList().stream().map(Suggestion::getText).sorted().toList();
    }

    @RootCommand("export")
    public static class Export {

        @Execute
        public void all(
                ConsoleCommandSender console,
                @Switch("silent") boolean silent,
                @Flag("format") @Suggest("json") String format,
                @Switch("force") boolean force
        ) {
        }

        @SubCommand("mine")
        public void mine(BukkitCommandSource source, @Switch("silent") boolean silent, @Flag("format") String format) {
            exported = silent + " " + format;
        }

        private String exported;
    }

    /** Imperat takes the flags of a subcommand in front of its name as well, so a client must not mark them as wrong. */
    @Test
    void aSubcommandThatHasTheFlagIsAHandlerOfIt() {
        var export = new Export();
        var tree = tree(export);

        assertEquals(List.of("flag", "mine", "switch"), visible(tree, player));
        assertEquals(List.of("-format", "-silent", "mine"), completions(player, "export "));
        assertEquals(List.of("-format", "-silent", "mine"), serverCompletions(tree, player, "export "));
        assertEquals(List.of("json"), completions(player, "export -format "));

        imperat.execute(imperat.wrapSender(player), "export -silent -format json mine");
        assertEquals("true json", export.exported);
    }

    @RootCommand("homes")
    public static class Homes {

        @Execute
        @Permission("homes.others")
        @ParseOrder(1)
        public void others(
                BukkitCommandSource source,
                @Named("owner") @Suggest("Alex") String owner,
                @Switch("silent") boolean silent,
                @Flag("sort") @Suggest("name") String sort
        ) {
        }

        @Execute
        @ParseOrder(2)
        public void own(
                BukkitCommandSource source,
                @Optional @Named("page") @Suggest("1") Integer page,
                @Switch("silent") boolean silent,
                @Flag("sort") @Suggest("name") String sort
        ) {
        }

        @SubCommand("top")
        public void top(BukkitCommandSource source) {
        }
    }

    @Test
    void aFlagOfSeveralOverloadsStaysForWhoeverMayUseOneOfThem() {
        var tree = tree(new Homes());

        assertEquals(List.of("flag", "page", "switch", "top"), visible(tree, player));
        assertEquals(List.of("-silent", "-sort", "1", "top"), serverCompletions(tree, player, "homes "));
        assertEquals(List.of("-silent", "-sort"), serverCompletions(tree, player, "homes -"));
        assertEquals(List.of("-silent", "-sort"), serverCompletions(tree, player, "homes 1 -"));
        assertEquals(List.of("-sort", "1", "top"), serverCompletions(tree, player, "homes -silent "));
        assertEquals(List.of("name"), serverCompletions(tree, player, "homes -sort "));
    }

    @RootCommand("report")
    public static class Report {

        @Execute
        @Permission("report.all")
        public void all(
                BukkitCommandSource source,
                @Switch("silent") boolean silent,
                @Flag("format") @Suggest("json") String format
        ) {
        }

        @SubCommand("mine")
        public void mine(BukkitCommandSource source, @Switch("silent") boolean silent, @Switch("short") boolean brief) {
        }
    }

    /** The flag of a subcommand may also stand in front of its name, where the command has the same one. */
    @Test
    void aFlagOfAPermittedSubcommandStaysInFrontOfIt() {
        var tree = tree(new Report());

        assertEquals(List.of("-short"), serverCompletions(tree, player, "report -silent mine "));
        assertEquals(List.of("mine"), serverCompletions(tree, player, "report "));
    }

    @RootCommand("motd")
    public static class Motd {

        @Execute
        @Permission("motd.set")
        @ParseOrder(1)
        public void set(BukkitCommandSource source, @Optional @Named("text") @Greedy String text, @Switch("silent") boolean silent) {
        }

        @Execute
        @ParseOrder(2)
        public void show(BukkitCommandSource source, @Switch("silent") boolean silent) {
        }
    }

    /** Greedy text takes the place of the flags, but only for those who have it. */
    @Test
    void aFlagBesideTextStaysForWhoeverMayNotUseTheText() {
        var tree = tree(new Motd());

        assertEquals(List.of("flag", "switch"), visible(tree, player));
        assertEquals(List.of("-silent"), serverCompletions(tree, player, "motd -"));

        player.addAttachment(plugin, "motd.set", true);
        assertEquals(List.of("text"), visible(tree, player));
    }

    @RootCommand("teleport")
    public static class Teleport {

        @Execute
        public void number(Player player, @Optional @Named("id") Integer id) {
        }

        @Execute
        public void name(ConsoleCommandSender console, @Optional @Named("name") String name) {
            lastName = name;
        }

        private String lastName;
    }

    /** Imperat gives the word to the first optional argument, whichever overload that is from. */
    @Test
    void theFirstOptionalArgumentStaysForEveryOverloadThatHasOne() {
        var teleport = new Teleport();
        var tree = tree(teleport);

        assertEquals(1, visible(tree, player).size());
        assertEquals(visible(tree, player), visible(tree, console));

        imperat.execute(imperat.wrapSender(console), "teleport spawn");
        assertEquals("spawn", teleport.lastName);
    }

    public static class Pathways {

        @PathwayCommand("stats offline <page>")
        public void offline(OfflinePlayer player, int page) {
        }

        @PathwayCommand("stats all <page>")
        public void all(BukkitCommandSource source, int page) {
        }
    }

    @Test
    void aTypeThatNothingProvidesIsHiddenFromSendersThatAreNotOne() {
        imperat.registerCommand(new Pathways());
        var tree = tree("stats");

        assertEquals(List.of("all"), visible(tree, console));
        assertEquals(List.of("all", "offline"), visible(tree, player));
        assertEquals(List.of("all"), completions(console, "stats "));
    }

    @RootCommand("free")
    @Permission("nobody.has.this")
    public static class Free {

        @SubCommand("fly")
        public void fly(Player player) {
        }

        @SubCommand("stop")
        public void stop(ConsoleCommandSender console) {
        }
    }

    @Test
    void ignoringPermissionsDoesNotIgnoreTheKindOfSender() {
        imperat.registerCommand(new Free());
        Objects.requireNonNull(imperat.getCommand("free")).setIgnoreACPermissions(true);
        var tree = tree("free");

        assertEquals(List.of("fly"), visible(tree, player));
        assertEquals(List.of("stop"), visible(tree, console));
        assertEquals(List.of("fly"), completions(player, "free "));
        assertEquals(List.of("stop"), completions(console, "free "));
    }

    @Test
    void commandsWithoutAMethodAreNeverHidden() {
        imperat.registerSimpleCommand(
                Command.create(imperat, "coded")
                        .subCommand(Command.create(imperat, "run")
                                            .pathway(CommandPathway.<BukkitCommandSource>builder()
                                                             .arguments(Argument.required("word", ArgumentTypes.string()))
                                                             .execute((source, context) -> source.asPlayer().closeInventory()))
                                            .build())
                        .build());
        var tree = tree("coded");

        for (CommandSender sender : List.of(console, player)) {
            assertTrue(tree.canUse(sender));
            assertEquals(List.of("run"), visible(tree, sender));
            assertEquals(List.of("word"), visible(tree, sender, "run"));
            assertEquals(List.of("run"), completions(sender, "coded "));
        }
    }

    /** Paper reads the commands of a data pack before anyone runs them, and refuses a function with one it cannot read. */
    @Test
    void dataPacksMayContainCommandsOfEveryKindOfSender() {
        imperat.registerCommand(new Party());
        imperat.registerCommand(new Maintenance());

        Stream.<Function<BukkitImperat<BukkitCommandSource>, BaseBrigadierManager<BukkitCommandSource>>>of(
                ModernPaperBrigadierManager::new, BukkitBrigadierManager::new
        ).forEach(manager -> {
            assertTrue(tree("maintenance", manager).canUse(NullCommandSender.INSTANCE));
            assertTrue(visible(tree("party", manager), NullCommandSender.INSTANCE).containsAll(List.of("create", "purge")));
        });
    }
}
