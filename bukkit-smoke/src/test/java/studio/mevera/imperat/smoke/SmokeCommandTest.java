package studio.mevera.imperat.smoke;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.backend.modern.ModernPaperBrigadierManager;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/** What the self test expects from a server has to be what Imperat itself makes of the line. */
class SmokeCommandTest {

    private final Answers answers = new Answers();
    private ServerMock server;
    private BukkitImperat<BukkitCommandSource> imperat;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        imperat = ImperatSmokePlugin.createImperat(MockBukkit.createMockPlugin(), answers);
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @TestFactory
    Stream<DynamicTest> answersEveryScenario() {
        imperat.registerCommands(new ToggleCommand(answers), new TypesCommand(answers));
        return Stream.of(Scenario.SMOKE, List.of(Scenario.GREEDY_SPACES), Scenario.TOGGLE, Scenario.TYPES).flatMap(List::stream).map(scenario ->
                DynamicTest.dynamicTest(scenario.name(), () -> assertEquals(scenario.answer(), run(scenario.line()))));
    }

    @Test
    void answersWithTheLocation() {
        server.addSimpleWorld("somewhere");

        assertEquals("location somewhere 1.0 2.5 -3.0", run("smoke location somewhere;1;2.5;-3"));
    }

    @Test
    void answersWithThePlayer() {
        server.addPlayer("Steve");

        assertEquals("player Steve", run("smoke player Steve"));
    }

    @Test
    void resetsWhenItIsConfirmed() {
        assertNull(run("smoke reset one"));
        assertNull(run("smoke reset one -force"));
        assertEquals("reset arena=one force=false", run("smoke reset one"));
        assertNull(run("smoke reset one"));
    }

    @Test
    void onlySuggestsWhatTheKindOfSenderCanRun() {
        assertEquals(List.of("maintenance"), suggest(Bukkit.getConsoleSender(), "smoke m"));
        assertEquals(List.of("future"), suggest(Bukkit.getConsoleSender(), "smoke f"));
        assertEquals(List.of("status"), suggest(Bukkit.getConsoleSender(), "smokefly "));
        assertEquals(List.of("-brief"), suggest(Bukkit.getConsoleSender(), "smokefly status "));

        Player player = server.addPlayer("Steve");
        assertEquals(List.of("fly", "future"), suggest(player, "smoke f"));
        assertEquals(List.of("fast", "status"), suggest(player, "smokefly "));
    }

    @Test
    void clientsOnlyHaveOneQuestionAtATime() {
        imperat.registerCommands(new ToggleCommand(answers), new TypesCommand(answers));
        var brigadier = new ModernPaperBrigadierManager<>(imperat);

        for (CommandSender sender : List.of(Bukkit.getConsoleSender(), server.addPlayer("Steve"))) {
            for (String command : List.of("smoke", "smokefly", ToggleCommand.NAME, TypesCommand.NAME)) {
                var node = brigadier.<CommandSender>parseCommandIntoNode(Objects.requireNonNull(imperat.getCommand(command)));

                assertEquals(List.of(), BrigadierRoute.positionsWithSeveralQuestions(node, sender), command);
            }
        }
    }

    private List<String> suggest(CommandSender sender, String line) {
        return imperat.autoComplete(imperat.wrapSender(sender), line).join().stream().sorted().toList();
    }

    private String run(String line) {
        answers.clear();
        imperat.execute(imperat.wrapSender(Bukkit.getConsoleSender()), line);
        return answers.last();
    }
}
