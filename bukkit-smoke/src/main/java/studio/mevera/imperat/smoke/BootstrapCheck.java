package studio.mevera.imperat.smoke;

import org.bukkit.Bukkit;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.smoke.SmokeReport.CheckFailure;

import java.util.List;

/**
 * Runs the command of the ImperatSmokeBootstrap plugin, which its bootstrapper registers. Has to be created before that
 * plugin is enabled.
 */
final class BootstrapCheck {

    private static final String PING = "smokeboot ping";
    private static final String PONG = "boot ping from ImperatSmokeBootstrap";
    /** What the function of the data pack in run-self-test.sh runs. Minecraft only loads it if the command exists by then. */
    private static final String FUNCTION = "function imperatsmoke:boot";

    private static final List<Scenario> SCENARIOS = List.of(
            new Scenario("bootstrap-command", PING, PONG),
            new Scenario("bootstrap-command-alias", "smkboot ping", PONG),
            new Scenario("bootstrap-command-namespace", "imperatsmokebootstrap:smokeboot ping", PONG),
            new Scenario("bootstrap-command-behind-execute-run", "execute run smkboot ping", PONG),
            new Scenario("bootstrap-command-item", "smokeboot give minecraft:stone 3", "boot give item=STONE amount=3"),
            new Scenario("bootstrap-command-game-mode", "smokeboot mode creative", "boot mode=CREATIVE"),
            new Scenario("bootstrap-command-in-function", FUNCTION, PONG)
    );

    private final List<String> beforeItsPlugin = Feedback.to(PING);

    void run(@NotNull SmokeReport report, @NotNull CommandRoute route) {
        report.check("bootstrap-command-before-its-plugin",
                () -> requireMessage("'ImperatSmokeBootstrap' is not enabled", beforeItsPlugin));
        runAgain(report, route, "");
    }

    /** The server has other trees after a data reload, and has read the functions again. */
    void runAgain(@NotNull SmokeReport report, @NotNull CommandRoute route, @NotNull String nameSuffix) {
        SCENARIOS.forEach(scenario -> report.check(scenario.name() + nameSuffix,
                () -> requireMessage(scenario.answer(), Feedback.to(scenario.line()))));
        report.check("bootstrap-command-world" + nameSuffix, () -> requireMessage(
                "boot world=" + Bukkit.getWorlds().getFirst().getName(), Feedback.to("smokeboot world minecraft:overworld")));
        report.check("bootstrap-command-suggestions" + nameSuffix, () -> {
            requireSuggestions(List.of("give", "mode", "ping", "world"), route.suggest("smokeboot "));
            requireSuggestions(List.of("minecraft:stone"), route.suggest("smkboot give minecraft:ston"));
            requireSuggestions(List.of("spectator", "survival"), route.suggest("smokeboot mode s"));
        });
    }

    private static void requireMessage(String part, List<String> messages) {
        if (messages.stream().noneMatch(message -> message.contains(part))) {
            throw new CheckFailure("expected '" + part + "' but got " + messages);
        }
    }

    private static void requireSuggestions(List<String> expected, List<String> suggestions) {
        if (!suggestions.containsAll(expected)) {
            throw new CheckFailure("expected " + expected + " but got " + suggestions);
        }
    }
}
