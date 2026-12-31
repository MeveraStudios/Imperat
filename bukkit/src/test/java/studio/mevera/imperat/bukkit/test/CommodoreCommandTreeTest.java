package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.event.server.ServerLoadEvent.LoadType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitConfigBuilder;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.GreedyArgumentType;
import studio.mevera.imperat.context.CommandContext;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Bukkit's own {@code args} node takes any line, hands it to the command and completes it. Imperat's nodes replace it,
 * and must not take anything of that away.
 */
class CommodoreCommandTreeTest extends SpigotServerTest {

    private static final List<String> RAN = new ArrayList<>();

    @RootCommand({"kick", "boot"})
    public static class Kick {
        @Execute
        public void run(BukkitCommandSource source, @Named("who") @Suggest({"alice", "bob"}) String who, @Switch({"silent", "s"}) boolean silent) {
            RAN.add("kick " + who + " " + silent);
        }
    }

    @RootCommand("fly")
    public static class Fly {
        @Execute
        public void run(BukkitCommandSource source, @Switch({"silent", "s"}) boolean silent) {
            RAN.add("fly " + silent);
        }
    }

    /** Two usages that have no argument name in common. */
    @RootCommand("tp")
    public static class Teleport {
        @Execute
        public void toPlayer(BukkitCommandSource source, @Named("target") @Suggest({"alice", "bob"}) String target) {
            RAN.add("tp " + target);
        }

        @Execute
        @Permission("tp.position")
        public void toPosition(
                BukkitCommandSource source,
                @Named("x") @Suggest({"10", "20"}) int x,
                @Named("z") @Suggest({"30", "40"}) int z
        ) {
            RAN.add("tp " + x + " " + z);
        }
    }

    @RootCommand({"ban", "eban", "punish"})
    public static class Ban {
        @Execute
        public void run(
                BukkitCommandSource source,
                @Named("who") @Suggest({"alice", "bob"}) String who,
                @Optional @Named("days") @Suggest({"7", "30"}) Integer days,
                @Optional @Named("broadcast") Boolean broadcast,
                @Flag({"reason", "r"}) @Suggest({"spam", "grief"}) String reason,
                @Flag({"template", "t"}) @Suggest({"first", "second"}) String template,
                @Switch({"silent", "s"}) boolean silent,
                @Switch({"ip", "i"}) boolean ip
        ) {
            RAN.add("ban " + who + " " + days + " " + broadcast + " " + reason + " " + template + " " + silent + " " + ip);
        }
    }

    @RootCommand({"shop", "eshop"})
    public static class Shop {
        @Execute
        public void run(BukkitCommandSource source, @Optional @Named("page") @Suggest({"1", "2"}) Integer page) {
            RAN.add("shop " + page);
        }

        @SubCommand({"add", "create", "new"})
        public void add(
                BukkitCommandSource source,
                @Named("who") @Suggest({"alice", "bob"}) String who,
                @Named("item") @Suggest({"dirt", "stone"}) String item,
                @Named("amount") @Suggest({"1", "64"}) int amount,
                @Named("price") @Suggest({"5", "10"}) double price,
                @Flag({"name", "n"}) @Suggest({"cheap", "rare"}) String name,
                @Flag({"lore", "l"}) String lore,
                @Flag({"enchant", "e"}) String enchant,
                @Switch({"glow", "g"}) boolean glow,
                @Switch({"silent", "s"}) boolean silent
        ) {
            RAN.add("shop add " + who + " " + item + " " + amount + " " + price + " " + name + " " + glow);
        }

        @SubCommand({"remove", "delete"})
        public void remove(BukkitCommandSource source, @Named("id") @Suggest({"one", "two"}) String id) {
            RAN.add("shop remove " + id);
        }
    }

    /** A subcommand behind an argument, and one that only staff may see. */
    @RootCommand("clan")
    public static class Clan {
        @Execute
        public void info(BukkitCommandSource source, @Named("clan") @Suggest({"red", "blue"}) String clan) {
            RAN.add("clan " + clan);
        }

        @SubCommand(value = "invite", attachTo = "<clan>")
        public void invite(BukkitCommandSource source, @Named("who") @Suggest({"alice", "bob"}) String who) {
            RAN.add("clan invite " + who);
        }

        @SubCommand("disband")
        @Permission("clan.staff")
        public void disband(BukkitCommandSource source, @Named("name") @Suggest({"red", "blue"}) String name) {
            RAN.add("clan disband " + name);
        }
    }

    public record Message(String text) {
    }

    public static class MessageType extends GreedyArgumentType<BukkitCommandSource, Message> {
        @Override
        public Message parse(CommandContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument, String input) {
            return new Message(input);
        }
    }

    /** The argument is greedy because of its type, without an annotation. */
    @RootCommand("say")
    public static class Say {
        @Execute
        public void run(BukkitCommandSource source, @Named("message") @Suggest({"hello", "world"}) Message message) {
            RAN.add("say " + message.text());
        }
    }

    @RootCommand("msg")
    public static class PrivateMessage {
        @Execute
        public void run(
                BukkitCommandSource source,
                @Named("who") @Suggest({"alice", "bob"}) String who,
                @Named("text") @Greedy @Suggest({"hello", "world"}) String text,
                @Switch({"silent", "s"}) boolean silent
        ) {
            RAN.add("msg " + who + " " + text + " " + silent);
        }
    }

    /** Everybody may use the command, but only staff may name another player. */
    @RootCommand("heal")
    public static class Heal {
        @Execute
        public void run(
                BukkitCommandSource source,
                @Optional @Named("who") @Permission("heal.others") @Suggest({"alice", "bob"}) String who,
                @Switch({"silent", "s"}) boolean silent
        ) {
            RAN.add("heal " + who + " " + silent);
        }
    }

    private CraftServer.CraftPlayer steve;

    @Override
    protected BukkitImperat<BukkitCommandSource> createImperat(BukkitConfigBuilder<BukkitCommandSource> builder) {
        return builder.argType(Message.class, new MessageType()).build();
    }

    /** The server has built its own nodes, and has not told that it has loaded yet. */
    @BeforeEach
    void enableCommands() {
        RAN.clear();
        List.of(new Kick(), new Fly(), new Teleport(), new Ban(), new Shop(), new Clan(), new Say(), new PrivateMessage(), new Heal())
                .forEach(imperat::registerCommand);
        steve = server.join("Steve");
        server.enableCommands();
    }

    private void finishLoading() {
        server.getPluginManager().callEvent(new ServerLoadEvent(LoadType.STARTUP));
    }

    private void grant(String... permissions) {
        for (String permission : permissions) {
            steve.addAttachment(MockBukkit.createMockPlugin("Permissions"), permission, true);
        }
        steve.updateCommands();
    }

    /** What the command of a sign does: which command ran, and what the player was told. */
    private List<String> clickSign(String line) throws CommandSyntaxException {
        RAN.clear();
        List<String> result = new ArrayList<>();
        result.add("result " + steve.clickSign(line));
        result.addAll(RAN);
        for (String message = steve.nextMessage(); message != null; message = steve.nextMessage()) {
            result.add(message);
        }
        return result;
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "kick alice", "kick alice -s", "kick -silent alice", "boot alice", "kick @p", "kick a:b", "kick ~5", "kick \u00dcnal", "kick \"al ice\"",
            "kick", "fly", "fly -s", "tp alice", "tp 10 30", "ban alice 7 true -r a=b -s", "eban alice", "ban alice -r=spam",
            "shop", "shop 2", "shop add alice dirt 1 5 -n x:y", "eshop new alice dirt 1 5", "shop 1 remove one", "shop nothing here",
            "clan red", "clan red invite alice", "clan disband red", "say hello world", "msg alice hi: there -s", "heal", "heal alice"
    })
    void aSignRunsTheSameCommandAsWithBukkitsNode(String line) throws CommandSyntaxException {
        List<String> expected = clickSign(line);
        assertTrue(expected.size() > 1, "the command or a message");

        finishLoading();

        assertEquals(expected, clickSign(line));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "kick ", "kick a", "boot ", "kick alice ", "kick alice -", "kick -s ", "kick -silent a", "kick a:b ", "kick @p -", "kick \u00dcnal ",
            "fly ", "fly -", "tp ",
            "ban ", "eban a", "ban alice ", "ban alice 7 ", "ban alice 7 true ", "ban -r ", "ban alice -r ", "ban alice -r spam ",
            "ban alice -r=sp", "ban alice 7 -t f", "ban alice 7 true -s -", "ban -r a=b a",
            "shop ", "shop a", "shop add ", "eshop create ", "shop new alice ", "shop add alice dirt 1 ", "shop add alice dirt 1 5 ",
            "shop add alice dirt 1 5 -n ", "shop add -n cheap ", "shop add alice -g d", "shop remove ", "shop delete o", "shop 1 add ",
            "clan ", "clan r", "clan red ", "clan red invite ", "clan red invite a",
            "say ", "say hello ", "say hello w", "msg ", "msg alice ", "msg alice hello w", "msg alice -s ", "heal ", "heal -"
    })
    void theClientShowsTheSameCompletionsAsWithBukkitsNode(String line) {
        List<String> expected = steve.completionsOf(line);
        assertFalse(expected.isEmpty(), "a line that can be completed");

        finishLoading();

        assertEquals(expected, steve.completionsOf(line));
    }

    /** The server must not tell what the player may not use. */
    @ParameterizedTest
    @ValueSource(strings = {"tp 1", "tp 10 ", "clan d", "heal a", "kick c", "shop 1 "})
    void theClientShowsNothingWhereBukkitsNodeShowsNothing(String line) {
        assertEquals(List.of(), steve.completionsOf(line));

        finishLoading();

        assertEquals(List.of(), steve.completionsOf(line));
    }

    @ParameterizedTest
    @ValueSource(strings = {"tp ", "tp 1", "tp 10 ", "tp 10 3", "clan ", "clan d", "clan disband ", "heal ", "heal a", "heal alice "})
    void morePermissionsBringTheSameCompletionsAsWithBukkitsNode(String line) {
        grant("tp.position", "clan.staff", "heal.others");
        List<String> expected = steve.completionsOf(line);
        assertFalse(expected.isEmpty(), "a line that can be completed");

        finishLoading();

        assertEquals(expected, steve.completionsOf(line));
    }

    /** The client reports an error if the tree does not take the whole line. */
    @ParameterizedTest
    @ValueSource(strings = {
            "kick alice", "kick alice -s", "kick -silent alice", "kick @p", "kick a:b", "kick ~5", "kick \u00dcnal", "kick \"al ice\"",
            "fly", "fly -s", "tp alice", "ban alice 7 true -r a=b -s", "ban -r=a:b @p 7",
            "shop 2", "shop add alice dirt 1 5 -n x:y", "shop add a:b -n \"x y\" dirt 1 5", "shop 1 remove one",
            "clan red", "clan red invite a:b", "say hello world", "msg a:b hi: there -s", "heal -s"
    })
    void theClientAcceptsACommandThatRuns(String line) {
        finishLoading();

        assertTrue(steve.accepts(line));
    }

    @Test
    void theClientKnowsTheCommand() {
        finishLoading();

        assertEquals("kick {<who> {<flags>}}", describe("kick"));
        assertEquals("fly {<flags>}", describe("fly"));
        assertEquals("ban {<who> {<days> {<broadcast> {<flags>}}}}", describe("ban"));
        assertEquals("clan {<clan> {invite {<who>}}}", describe("clan"));
        assertEquals("tp {<target>}", describe("tp"));
        assertEquals("msg {<who> {<text>}}", describe("msg"));
        assertEquals("heal {<flags>}", describe("heal"));

        grant("tp.position", "clan.staff", "heal.others");
        assertEquals("clan {<clan> {invite {<who>}}, disband {<name>}}", describe("clan"));
        assertEquals("tp {<x|target> {<z>}}", describe("tp"));
        assertEquals("heal {<who> {<flags>}}", describe("heal"));
    }

    /** The server also takes a subcommand behind an optional argument. The client only has to ask there. */
    @Test
    void subcommandsAreDescribedOnce() {
        finishLoading();

        String add = "{<who> {<item> {<amount> {<price> {<flags>}}}}}";
        assertEquals("shop {<page> {<args>}, add " + add + ", create " + add + ", delete {<id>}, new " + add + ", remove {<id>}}", describe("shop"));
    }

    /** The server builds a node for every way to it, on the main thread for each player who joins. */
    @Test
    void flagsDoNotMultiplyTheNodes() {
        finishLoading();

        for (String label : List.of("ban", "eban", "punish")) {
            assertTrue(nodesIn(steve.tree().getChild(label)) <= 5, label + ": who, days, broadcast and the flags");
        }
        for (String label : List.of("shop", "eshop")) {
            assertTrue(nodesIn(steve.tree().getChild(label)) <= 25, label + " has " + nodesIn(steve.tree().getChild(label)));
        }
    }

    private String describe(String label) {
        return describe(steve.tree().getChild(label));
    }

    private static String describe(CommandNode<?> node) {
        String children = node.getChildren().stream().map(CommodoreCommandTreeTest::describe).sorted().collect(Collectors.joining(", "));
        return node.getUsageText() + (children.isEmpty() ? "" : " {" + children + "}");
    }

    private static int nodesIn(CommandNode<?> node) {
        return 1 + node.getChildren().stream().mapToInt(CommodoreCommandTreeTest::nodesIn).sum();
    }
}
