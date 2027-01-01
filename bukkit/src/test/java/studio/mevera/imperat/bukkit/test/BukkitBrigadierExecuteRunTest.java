package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Switch;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code /execute ... run} hands the whole line to the command behind it, which only gets to know where its own part
 * starts. After the value of a flag it does not even know that.
 */
class BukkitBrigadierExecuteRunTest {

    @RootCommand({"money", "cash"})
    public static class Money {
        private final List<String> sources = new ArrayList<>();
        private String lastCall;

        @Execute
        public void show(BukkitCommandSource source) {
            lastCall = "show";
        }

        @SubCommand("give")
        public void give(
                BukkitCommandSource source,
                @Named("player") String player,
                @Named("amount") int amount,
                @Optional @Named("currency") String currency,
                @Flag({"reason", "r"}) String reason,
                @Switch({"silent", "s"}) boolean silent
        ) {
            sources.add(source.name());
            lastCall = "give " + player + " " + amount + " " + currency + " " + reason + " " + silent;
        }

        @SubCommand("note")
        public void note(BukkitCommandSource source, @Named("text") @Greedy String text) {
            lastCall = "note " + text;
        }
    }

    private final Money money = new Money();
    private BrigadierHarness dispatcher;
    private ServerMock server;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        TestImperatPlugin plugin = MockBukkit.load(TestImperatPlugin.class);
        BukkitImperat<BukkitCommandSource> imperat = BukkitImperat.builder(plugin).build();
        imperat.registerCommand(money);
        dispatcher = new BrigadierHarness(imperat, "money").withExecute()
                             .withLabel("cash", "money")
                             .withLabel("shop:money", "money")
                             .withLabel("shop:cash", "money");
        player = server.addPlayer("Steve");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @ParameterizedTest
    @CsvSource({
            "'',                             show",
            "give Alex 5,                    give Alex 5 null null false",
            "give Alex 5 coins,              give Alex 5 coins null false",
            "give Alex 5 -s,                 give Alex 5 null null true",
            "give Alex 5 -r gift,            give Alex 5 null gift false",
            "give Alex 5 -r gift coins,      give Alex 5 coins gift false",
            "give Alex 5 -r gift -s coins,   give Alex 5 coins gift true",
            "give Alex 5 coins -s -r gift,   give Alex 5 coins gift true",
            "give -r gift Alex 5,            give Alex 5 null gift false",
            // Words of the command that look like the beginning of one.
            "give money 5 -r cash coins,     give money 5 coins cash false",
            "give run 5 -r money run,        give run 5 run money false",
            "note run money give Alex 5,     note run money give Alex 5"
    })
    void theCommandGetsItsOwnPartOfTheLine(String arguments, String expected) {
        for (String prefix : List.of(
                "",
                "execute run ",
                "execute as Alex run ",
                "execute as money run ",
                "execute as run run ",
                "execute as money as run run execute as money run ",
                "execute everyone run ",
                "return run ",
                "return run execute as money run ",
                "execute as Alex run return run ",
                "sudo ",
                "execute as Alex run sudo ",
                "/",
                "/execute run ",
                "/execute as money run ",
                "/return run "
        )) {
            for (String label : List.of("money", "cash", "shop:money", "shop:cash")) {
                String line = (prefix + label + " " + arguments).trim();
                money.lastCall = null;
                dispatcher.run(player, line);
                assertEquals(expected, money.lastCall, line);
            }
        }
    }

    @Test
    void aForkRunsTheCommandOnceForEachSource() {
        server.addPlayer("Alex");

        dispatcher.run(player, "execute everyone run money give Alex 5 -r money coins");

        assertEquals(List.of("Steve", "Alex"), money.sources);
        assertEquals("give Alex 5 coins money false", money.lastCall);
    }
}
