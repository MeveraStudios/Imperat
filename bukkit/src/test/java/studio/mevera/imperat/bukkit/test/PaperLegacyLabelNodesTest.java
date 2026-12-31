package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import org.bukkit.command.CommandSender;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Shortcut;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/** The Brigadier node of every label of a command on Paper versions with the {@code CommandRegisteredEvent}. */
class PaperLegacyLabelNodesTest {

    /** The alias "cash" comes before the name in the command map, "wallet" comes after it. */
    @RootCommand({"money", "cash", "wallet"})
    public static class Money {
        private String lastCall;

        @Execute
        public void show(BukkitCommandSource source) {
            lastCall = "show";
        }

        @SubCommand("give")
        public void give(BukkitCommandSource source, @Named("reason") @Suggest({"salary", "gift"}) String reason) {
            lastCall = "give " + reason;
        }
    }

    @RootCommand({"money", "coins"})
    public static class OtherMoney {
        @SubCommand("steal")
        public void steal(BukkitCommandSource source) {
        }
    }

    @RootCommand({"travel", "go"})
    public static class Travel {
        private String lastCall;

        @Execute
        public void run(
                BukkitCommandSource source,
                @Named("place") @Suggest({"spawn", "market"}) String place,
                @Flag({"speed", "s"}) @Suggest({"slow", "fast"}) String speed
        ) {
            lastCall = place + " " + speed;
        }
    }

    @RootCommand({"secret", "hidden"})
    @Permission("secret.use")
    public static class Secret {
        @Execute
        public void run(BukkitCommandSource source) {
        }
    }

    @RootCommand({"chat", "c"})
    public static class Chat {
        @Execute
        public void tell(
                BukkitCommandSource source,
                @Named("target") @Suggest({"Alex", "Steve"}) String target,
                @Flag({"color", "co"}) @Suggest({"red", "blue"}) String color,
                @Named("text") @Suggest({"hello world", "hello there"}) @Greedy String text
        ) {
        }

        @SubCommand({"send", "s"})
        public void send(
                BukkitCommandSource source,
                @Flag({"color", "co"}) @Suggest({"red", "blue"}) String color,
                @Named("message") @Suggest({"good day", "good night"}) @Greedy String message
        ) {
        }
    }

    /** All greedy text is in subcommands: nothing else suggests it when the subcommand is not recognized. */
    @RootCommand({"mail", "m"})
    public static class Mail {
        @Execute
        public void open(BukkitCommandSource source) {
        }

        @SubCommand({"send", "s"})
        public void send(
                BukkitCommandSource source,
                @Named("message") @Suggest({"good day", "good night", "bye now"}) @Greedy String message
        ) {
        }

        @SubCommand("to")
        public void to(
                BukkitCommandSource source,
                @Named("who") @Suggest({"Alex", "Steve"}) String who,
                @Flag({"color", "co"}) @Suggest({"red", "blue"}) String color,
                @Named("text") @Suggest({"hello world", "hello there"}) @Greedy String text
        ) {
        }
    }

    @RootCommand({"island", "is"})
    public static class Island {
        @SubCommand("home")
        @Shortcut("home")
        public void home(BukkitCommandSource source, @Named("number") @Suggest({"1", "2"}) int number) {
        }
    }

    private static class Foreign extends org.bukkit.command.Command {
        Foreign(String name) {
            super(name);
        }

        @Override
        public boolean execute(@NotNull CommandSender sender, @NotNull String label, String @NotNull [] args) {
            return true;
        }
    }

    private final Money money = new Money();
    private LegacyPaperServer paper;
    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        ServerMock server = MockBukkit.mock();
        paper = new LegacyPaperServer(server);
        imperat = paper.imperat("Shop");
        player = server.addPlayer("Steve");
    }

    @AfterEach
    void tearDown() {
        paper.close();
        MockBukkit.unmock();
    }

    private void register(Object command) {
        imperat.registerCommand(command);
        paper.syncCommands();
    }

    private Set<String> subcommandsOf(String label) {
        return paper.node(label).getChildren().stream()
                       .filter(LiteralCommandNode.class::isInstance)
                       .map(CommandNode::getName)
                       .collect(Collectors.toSet());
    }

    private void assertMoneyTree(String... labels) {
        for (String label : labels) {
            assertNotNull(paper.node(label), "/" + label);
            assertEquals(label, paper.node(label).getLiteral());
            assertEquals(Set.of("give"), subcommandsOf(label), "/" + label);
        }
    }

    private void assertMoneyTreeEverywhere() {
        assertMoneyTree("money", "cash", "wallet", "shop:money", "shop:cash", "shop:wallet");
    }

    @Test
    void everyLabelHasItsOwnNode() {
        register(money);

        assertMoneyTreeEverywhere();
    }

    @ParameterizedTest
    @ValueSource(strings = {"money", "cash", "wallet", "shop:money", "shop:cash", "shop:wallet"})
    void everyLabelRunsAndCompletes(String label) {
        register(money);

        assertEquals(List.of("gift", "salary"), paper.dispatcher().suggest(player, label + " give "));
        assertEquals(List.of("give"), paper.client(player).suggest(player, label + " "));
        assertTrue(paper.client(player).accepts(player, label + " give gift"));

        paper.dispatcher().run(player, label + " give gift");
        assertEquals("give gift", money.lastCall);
    }

    @ParameterizedTest
    @ValueSource(strings = {"travel", "go", "shop:travel", "shop:go"})
    void argumentsAfterAFlagStayUsable(String label) {
        var travel = new Travel();
        register(travel);

        assertTrue(paper.client(player).accepts(player, label + " -speed fast spawn"));
        paper.dispatcher().run(player, label + " -speed fast spawn");
        assertEquals("spawn fast", travel.lastCall);
        assertTrue(paper.dispatcher().suggest(player, label + " -speed fast ").containsAll(List.of("market", "spawn")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "s", "A", "-co ", "-co r", "-co=", "-co=r", "-co red ",
            "Alex ", "Alex h", "Alex hello ", "Alex hello w", "Alex -", "Alex -co ", "Alex -co=", "Alex hello -co ", "Alex hello -co=",
            "send ", "send g", "send good ", "send good n", "send -", "send -co ", "send -co=b", "send good -co=",
            "s good n", "s good -co ", "s good -co="
    })
    void everyLabelCompletesLikeTheName(String arguments) {
        register(new Chat());

        assertCompletesLikeTheName("chat", "c", arguments);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "s", "send ", "send g", "send good ", "send good n", "send bye n",
            "s good ", "s good n",
            "to ", "to A", "to Alex ", "to Alex h", "to Alex hello ", "to Alex hello w",
            "to Alex -co ", "to Alex -co=", "to Alex hello -co "
    })
    void everyLabelCompletesTheTextOfASubcommandLikeTheName(String arguments) {
        register(new Mail());

        assertCompletesLikeTheName("mail", "m", arguments);
    }

    private void assertCompletesLikeTheName(String name, String alias, String arguments) {
        List<String> expected = paper.dispatcher().suggest(player, name + " " + arguments);
        assertFalse(expected.isEmpty());
        for (String label : List.of(alias, "shop:" + name, "shop:" + alias)) {
            assertEquals(expected, paper.dispatcher().suggest(player, label + " " + arguments), "/" + label);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"money", "cash", "shop:money", "shop:cash"})
    void everyLabelTakesAnyCharacter(String label) {
        register(money);

        assertTrue(paper.client(player).accepts(player, label + " give @a[name=*]"));
        paper.dispatcher().run(player, label + " give @a[name=*]");
        assertEquals("give @a[name=*]", money.lastCall);
    }

    @ParameterizedTest
    @ValueSource(strings = {"travel", "go", "shop:travel", "shop:go"})
    void everyLabelRunsBehindExecute(String label) {
        var travel = new Travel();
        register(travel);

        for (String time : List.of("first tree", "tree after a data reload")) {
            for (var line : Map.of("spawn", "spawn null", "spawn -speed fast", "spawn fast", "-speed go spawn", "spawn go").entrySet()) {
                travel.lastCall = null;
                paper.dispatcher().withExecute().run(player, "execute as Alex run " + label + " " + line.getKey());
                assertEquals(line.getValue(), travel.lastCall, line.getKey() + ", " + time);
            }
            paper.syncCommands();
        }
    }

    @Test
    void aShortcutHasItsOwnNodes() {
        register(new Island());

        for (String label : List.of("home", "shop:home", "is home", "shop:is home")) {
            assertEquals(List.of("1", "2"), paper.dispatcher().suggest(player, label + " "), "/" + label);
        }

        imperat.unregisterCommand("island");
        paper.syncCommands();
        assertNull(paper.node("home"));
        assertNull(paper.node("shop:home"));
    }

    @Test
    void everyLabelIsHiddenWithoutThePermission() {
        register(new Secret());

        for (String label : List.of("secret", "hidden", "shop:secret", "shop:hidden")) {
            assertFalse(paper.client(player).accepts(player, label), "/" + label);
        }

        player.setOp(true);
        for (String label : List.of("secret", "hidden", "shop:secret", "shop:hidden")) {
            assertTrue(paper.client(player).accepts(player, label), "/" + label);
        }
    }

    @Test
    void theNodesAreStillThereAfterADataReload() {
        register(money);

        paper.syncCommands();
        assertMoneyTreeEverywhere();
        paper.syncCommands();
        assertMoneyTreeEverywhere();
    }

    @Test
    void theEventMayComeFromAnotherThread() {
        imperat.registerCommand(money);

        CompletableFuture.runAsync(paper::syncCommands).join();

        assertMoneyTreeEverywhere();
    }

    @Test
    void anotherPluginsCommandKeepsItsNode() {
        paper.knownCommands().put("cash", new Foreign("cash"));
        register(money);

        assertTrue(paper.hasDefaultNode("cash"));
        assertMoneyTree("money", "wallet", "shop:money", "shop:cash", "shop:wallet");
    }

    /** The name is taken before Imperat registers, so only the namespaced label is left for it. */
    @Test
    void aCommandWhoseNameIsTakenKeepsItsNamespacedNode() {
        var foreign = new Foreign("money");
        foreign.setLabel("money");
        paper.knownCommands().put("money", foreign);
        register(money);

        assertTrue(paper.hasDefaultNode("money"));
        assertMoneyTree("cash", "wallet", "shop:money", "shop:cash", "shop:wallet");
    }

    @Test
    void twoPluginsWithTheSameCommandGetTheirOwnTrees() {
        BukkitImperat<BukkitCommandSource> bank = paper.imperat("Bank");
        imperat.registerCommand(money);
        bank.registerCommand(new OtherMoney());
        paper.syncCommands();

        assertMoneyTreeEverywhere();
        for (String label : List.of("coins", "bank:money", "bank:coins")) {
            assertEquals(Set.of("steal"), subcommandsOf(label), "/" + label);
        }
    }

    @Test
    void unregisteringRemovesTheNodesOfEveryLabel() {
        register(money);

        imperat.unregisterCommand("money");
        paper.syncCommands();

        for (String label : List.of("money", "cash", "wallet", "shop:money", "shop:cash", "shop:wallet")) {
            assertNull(paper.node(label), "/" + label);
        }
    }

    /** Another plugin may put an entry back into the command map that Imperat has already removed. */
    @Test
    void anUnregisteredCommandGetsNoNodes() {
        register(money);
        var staleEntry = paper.knownCommands().get("money");
        imperat.unregisterAllCommands();
        paper.knownCommands().put("money", staleEntry);
        paper.knownCommands().put("cash", staleEntry);

        paper.syncCommands();
        assertTrue(paper.hasDefaultNode("money"));
        assertTrue(paper.hasDefaultNode("cash"));

        imperat.registerCommand(new OtherMoney());
        paper.syncCommands();
        assertTrue(paper.hasDefaultNode("money"));
        assertTrue(paper.hasDefaultNode("cash"));
        assertEquals(Set.of("steal"), subcommandsOf("shop:money"));
    }

    @Test
    void registeringAgainReplacesTheNodesOfEveryLabel() {
        register(money);

        Command<BukkitCommandSource> command = imperat.getCommand("money");
        command.addAliases("purse");
        command.addSubCommand(
                Command.create(imperat, "take")
                        .pathway(CommandPathway.<BukkitCommandSource>builder().execute((source, context) -> {
                        }))
                        .build(),
                ""
        );
        imperat.updateCommand(command);
        paper.syncCommands();

        for (String label : List.of("money", "cash", "wallet", "purse")) {
            assertEquals(Set.of("give", "take"), subcommandsOf(label), "/" + label);
            assertEquals(Set.of("give", "take"), subcommandsOf("shop:" + label), "/shop:" + label);
        }
    }
}
