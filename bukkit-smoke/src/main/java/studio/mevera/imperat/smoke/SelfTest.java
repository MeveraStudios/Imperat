package studio.mevera.imperat.smoke;

import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.backend.capability.BukkitCapability;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.smoke.CommandRoute.Outcome;
import studio.mevera.imperat.smoke.SmokeReport.CheckFailure;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;

/** Runs the test commands as the console, before and after a data reload, and reports what went wrong. */
final class SelfTest implements Listener {

    private static final long RELOAD_TIMEOUT_TICKS = 60 * 20;

    private final JavaPlugin plugin;
    private final BukkitImperat<BukkitCommandSource> imperat;
    private final Answers answers;
    private final SmokeReport report;
    private final ServerRoute server;
    private final BrigadierRoute brigadier;
    private final List<CommandRoute> routes;
    private final @Nullable BootstrapCheck bootstrap;
    private final Runnable whenFinished;
    private boolean reloading;

    /** @param bootstrap {@code null} if the server lacks what it needs */
    SelfTest(
            JavaPlugin plugin,
            BukkitImperat<BukkitCommandSource> imperat,
            Answers answers,
            SmokeReport report,
            ServerRoute server,
            BrigadierRoute brigadier,
            @Nullable BootstrapCheck bootstrap,
            Runnable whenFinished
    ) {
        this.plugin = plugin;
        this.imperat = imperat;
        this.answers = answers;
        this.report = report;
        this.server = server;
        this.brigadier = brigadier;
        this.routes = List.of(server, brigadier);
        this.bootstrap = bootstrap;
        this.whenFinished = whenFinished;
    }

    void start() {
        report.info("BACKEND " + imperat.capability() + " on Minecraft " + Bukkit.getMinecraftVersion());
        report.check("backend", () -> requireEquals(BukkitCapability.MODERN_NATIVE_BRIGADIER, imperat.capability()));

        for (CommandRoute route : routes) {
            Scenario.SMOKE.forEach(scenario -> checkScenario(route, scenario, scenario.name()));
            checkScenario(route, locationScenario(), "location");
            checkSuggestions(route, "", "");
        }
        checkScenario(brigadier, Scenario.GREEDY_SPACES, Scenario.GREEDY_SPACES.name());
        // The other route has no commands but the one in the line, so it does not know /execute.
        Scenario.EXECUTE_RUN.forEach(scenario -> checkScenario(server, scenario, scenario.name()));
        checkSuggestions(server, "execute run ", "-behind-execute-run");
        checkProviderSuggestions();
        checkPermission();
        checkMessages();
        checkConfirmation();
        checkSenderType();
        checkOneQuestion("smoke");
        checkOneQuestion("smokefly");
        checkArgumentNamedSwitch();
        checkRegisteredTypes();
        checkItems();
        if (bootstrap != null) {
            bootstrap.run(report, brigadier);
        }
        checkLateRegistration();
        checkCreationAfterStartup();
        reloadData();
    }

    private void checkScenario(CommandRoute route, Scenario scenario, String name) {
        report.check(name + "/" + route.name(), () -> requireOutcome(scenario.answer(), route.run(scenario.line())));
    }

    private static Scenario locationScenario() {
        String world = Bukkit.getWorlds().getFirst().getName();
        return new Scenario("location", "smoke location " + world + ";1;2.5;-3", "location " + world + " 1.0 2.5 -3.0");
    }

    /** @param before what the line has in front of {@link SmokeCommand} */
    private void checkSuggestions(CommandRoute route, String before, String nameSuffix) {
        report.check("suggest-subcommands" + nameSuffix + "/" + route.name(),
                () -> requireSuggestions(route, before + "smoke p", List.of("ping", "player"), List.of("give")));
        report.check("suggest-flags" + nameSuffix + "/" + route.name(),
                () -> requireSuggestions(route, before + "smoke give apple bob -", List.of("-amount", "-silent"), List.of()));
        report.check("suggest-flag-value" + nameSuffix + "/" + route.name(),
                () -> requireSuggestions(route, before + "smoke give apple -amount ", List.of("1", "64"), List.of("-silent")));
        report.check("suggest-multi-token-flag-value" + nameSuffix + "/" + route.name(),
                () -> requireSuggestions(route, before + "smoke drop apple -at 1 -2 ", List.of("0", "100"), List.of("-at")));
    }

    private void checkProviderSuggestions() {
        report.check("suggest-from-provider",
                () -> requireSuggestions(brigadier, "smoke color ", List.of("red", "green", "blue"), List.of()));
        report.check("suggest-from-provider-by-prefix",
                () -> requireSuggestions(brigadier, "smoke color r", List.of("red"), List.of("green", "blue")));
        List<String> accounts = List.of("alice", "bob");
        report.check("suggest-from-asynchronous-provider",
                () -> requireSuggestions(brigadier, "smoke account ", accounts, List.of("blocking")));
        report.check("suggest-flag-value-from-asynchronous-provider",
                () -> requireSuggestions(brigadier, "smoke account x -to ", accounts, List.of("blocking")));
        report.check("suggest-inline-flag-value-from-asynchronous-provider",
                () -> requireSuggestions(brigadier, "smoke account x -to=", List.of("-to=alice", "-to=bob"), List.of("-to=blocking")));
        report.check("autocomplete-from-asynchronous-provider", () -> requireEquals(
                accounts, imperat.autoComplete(imperat.wrapSender(Bukkit.getConsoleSender()), "smoke account x -to ").join()));
        report.check("suggest-with-tooltip", () -> requireEquals(
                Map.of("archer", "A bow and 64 arrows", "miner", "<kit>"), brigadier.tooltips("smoke kit ")));
        report.check("suggest-mapped-argument",
                () -> requireSuggestions(brigadier, "smoke warp m", List.of("market", "mine"), List.of("spawn")));
        // The node of the text suggests the flags together with what the provider of the text finds.
        report.check("suggest-flags-beside-optional-greedy",
                () -> requireSuggestions(brigadier, "smoke say -", List.of("-silent"), List.of()));
        report.check("suggest-placeholder", () -> {
            requireSuggestions(brigadier, "smoke offset ", List.of("<offset>"), List.of());
            requireSuggestions(brigadier, "smoke offset 1 ", List.of("<offset>"), List.of());
            requireSuggestions(brigadier, "smoke offset 1 -2 3.5 ", List.of("<label>"), List.of());
        });
        report.check("suggest-no-placeholder-for-typed-text", () -> {
            requireEquals(List.of(), brigadier.suggest("smoke offset 1"));
            requireEquals(List.of(), brigadier.suggest("smoke offset 1 -2 3.5 h"));
        });
        checkSuggestionExecutor();
    }

    /** The command map does not wait for a provider on another thread, so it only has an answer from this one. */
    private void checkSuggestionExecutor() {
        Executor before = imperat.config().getSuggestionExecutor();
        imperat.config().setSuggestionExecutor(Runnable::run);
        try {
            report.check("suggest-from-provider-on-calling-thread", () -> {
                requireSuggestions(server, "smoke color ", List.of("red", "green", "blue"), List.of());
                requireSuggestions(brigadier, "smoke color r", List.of("red"), List.of("green", "blue"));
            });
        } finally {
            imperat.config().setSuggestionExecutor(before);
        }
    }

    /** The scenarios already run the subcommand with its permission. */
    private void checkPermission() {
        report.check("permission-shows-subcommand", () -> requireEquals(true, brigadier.showsSubcommand("smoke", "secret")));

        PermissionAttachment revoked = Bukkit.getConsoleSender().addAttachment(plugin, SmokeCommand.SECRET_PERMISSION, false);
        try {
            for (CommandRoute route : routes) {
                report.check("permission-revoked/" + route.name(), () -> requireEquals(null, route.run("smoke secret").answer()));
            }
            report.check("permission-revoked-hides-subcommand",
                    () -> requireEquals(false, brigadier.showsSubcommand("smoke", "secret")));
        } finally {
            revoked.remove();
        }
    }

    /** A message can depend on who receives it. */
    private void checkMessages() {
        Set<String> asked = new HashSet<>();
        imperat.config().setResponseContentResolver((key, context, defaultText) -> {
            asked.add(key.getKey() + " for " + context.source().name());
            return null;
        });
        try {
            for (CommandRoute route : routes) {
                report.check("message-for-source/" + route.name(), () -> {
                    asked.clear();
                    route.run("smoke warp nowhere");
                    requireEquals(Set.of(ResponseKey.UNKNOWN_VALUE.getKey() + " for " + Bukkit.getConsoleSender().getName()), asked);
                });
            }
        } finally {
            imperat.config().setResponseContentResolver((key, context, defaultText) -> null);
        }
    }

    private void checkConfirmation() {
        for (CommandRoute route : routes) {
            report.check("confirmation/" + route.name(), () -> {
                String line = "smoke reset " + route.name();
                requireOutcome(null, route.run(line));
                requireOutcome(null, route.run(line + " -force"));
                requireOutcome("ping", route.run("smoke ping"));
                requireOutcome("reset arena=" + route.name() + " force=false", route.run(line));
                requireOutcome(null, route.run(line));
            });
        }
    }

    private void checkSenderType() {
        report.check("sender-type-shows-subcommand", () -> requireEquals(true, brigadier.showsSubcommand("smoke", "maintenance")));
        report.check("sender-type-hides-subcommand", () -> requireEquals(false, brigadier.showsSubcommand("smoke", "fly")));
        report.check("sender-type-suggestions", () -> {
            var console = imperat.wrapSender(Bukkit.getConsoleSender());
            requireEquals(List.of("maintenance"), imperat.autoComplete(console, "smoke m").join());
            requireEquals(List.of("future"), imperat.autoComplete(console, "smoke f").join());
            requireEquals(List.of("status"), imperat.autoComplete(console, "smokefly ").join());
        });
        report.check("sender-type-hides-argument-beside-subcommand", () -> {
            requireEquals(true, brigadier.showsSubcommand("smokefly", "status"));
            requireEquals(false, brigadier.showsSubcommand("smokefly", "speed"));
            requireEquals(List.of("status"), brigadier.suggest("smokefly "));
        });
        report.check("sender-type-keeps-flags-of-subcommand", () -> {
            var console = imperat.wrapSender(Bukkit.getConsoleSender());
            requireEquals(List.of("-brief"), imperat.autoComplete(console, "smokefly status ").join());
            requireEquals(List.of("-brief"), brigadier.suggest("smokefly status "));
        });
    }

    private void checkOneQuestion(String command) {
        report.check("one-question-at-a-time/" + command,
                () -> requireEquals(List.of(), brigadier.positionsWithSeveralQuestions(command)));
    }

    private void checkArgumentNamedSwitch() {
        report.check("argument-named-switch-registration", () -> {
            try {
                imperat.registerCommand(new ToggleCommand(answers));
            } catch (RuntimeException | StackOverflowError e) {
                // Otherwise the data reload would register it again.
                imperat.unregisterCommand(ToggleCommand.NAME);
                throw e;
            }
        });
        for (CommandRoute route : routes) {
            Scenario.TOGGLE.forEach(scenario -> checkScenario(route, scenario, scenario.name()));
        }
        checkOneQuestion(ToggleCommand.NAME);
    }

    private void checkRegisteredTypes() {
        report.check("registered-types-registration", () -> imperat.registerCommand(new TypesCommand(answers)));
        for (CommandRoute route : routes) {
            Scenario.TYPES.forEach(scenario -> checkScenario(route, scenario, scenario.name()));
        }
        report.check("registered-type-keeps-suggestions", () -> {
            requireEquals(List.of("0", "64"), brigadier.suggest("smoketypes spot "));
            requireEquals(List.of("0", "64"), brigadier.suggest("smoketypes spot 1 ~ "));
            requireEquals(List.of("home"), brigadier.suggest("smoketypes spot 1 ~ -3 "));
            requireEquals(List.of("home"), brigadier.suggest("smoketypes percent 150 "));
        });
        report.check("registered-type-keeps-suggestions-of-other-usage", () -> {
            requireSuggestions(brigadier, "smoketypes send bob letter ", List.of("7"), List.of("letter"));
            requireSuggestions(brigadier, "smoketypes send 5 1 ~ ", List.of("0", "64"), List.of());
            requireSuggestions(brigadier, "smoketypes send 5 1 ~ -3 ", List.of("home"), List.of());
        });
        report.check("registered-type-with-native-suggestions-suggests",
                () -> requireSuggestions(brigadier, "smoketypes targets @", List.of("@a", "@e"), List.of()));
        checkOneQuestion(TypesCommand.NAME);
    }

    private void checkItems() {
        report.check("items-registration", () -> imperat.registerCommand(new ItemCommand(answers)));
        // Since Minecraft 26.4 its tree has sources of another type than the nodes that Paper gives to the other route.
        ItemCommand.SCENARIOS.forEach(scenario -> checkScenario(server, scenario, scenario.name()));
        report.check("item-for-source-of-plugin", () -> {
            answers.clear();
            requireEquals(null, imperat.execute(imperat.wrapSender(Bukkit.getConsoleSender()), ItemCommand.GIVE.line()).getError());
            requireEquals(ItemCommand.GIVE.answer(), answers.last());
        });
        report.check("item-suggestions", () -> requireSuggestions(
                brigadier, "smokeitem give minecraft:ston", List.of("minecraft:stone", "minecraft:stonecutter"), List.of("minecraft:dirt")));
        report.check("target-selector-suggestions",
                () -> requireSuggestions(brigadier, "smokeitem select @", List.of("@a", "@e"), List.of()));
        checkOneQuestion(ItemCommand.NAME);
    }

    private void checkLateRegistration() {
        report.check("late-registration", () -> {
            requireOutcome("late on", server.run("smoke late on"));
            requireOnEveryRoute("late word=hello", "smokelate hello");
            requireOnEveryRoute("late word=hello", "smklate hello");
        });
        report.check("late-registration-twice", () -> {
            requireOutcome("late off", server.run("smoke late off"));
            requireGone("smokelate hello");
            requireGone("smklate hello");
            requireOutcome("late on", server.run("smoke late on"));
            requireOnEveryRoute("late word=again", "smokelate again");
        });
    }

    /** By now Paper does not let the plugin hook its registration event, so these commands go to the command map. */
    private void checkCreationAfterStartup() {
        report.check("creation-after-startup", () -> {
            BukkitImperat<BukkitCommandSource> late = BukkitImperat.builder(plugin).build();
            requireEquals(BukkitCapability.PLAIN_COMMAND_MAP, late.capability());
            late.registerCommands(new KeyCommand(answers), new ModeCommand(answers));
            requireOnEveryRoute("key minecraft:stone", "smokekey minecraft:stone");
            requireOnEveryRoute("key minecraft:stone", "smkkey minecraft:stone");
            requireOnEveryRoute("mode CREATIVE", "smokemode creative");
        });
        for (CommandRoute route : routes) {
            report.check("creation-after-startup-suggestions/" + route.name(),
                    () -> requireSuggestions(route, "smokemode s", List.of("spectator", "survival"), List.of("creative")));
        }
        report.check("creation-after-startup-asynchronous-suggestions", () -> {
            List<String> fromMainThread = server.suggest("smokemode s");
            requireEquals(fromMainThread, AsynchronousSuggestions.of("/smokemode s"));
            requireEquals(fromMainThread, AsynchronousSuggestions.of("/imperatsmoke:smokemode s"));
        });
        // The client completes these, and the server the rest. An answer here would take the place of both.
        report.check("no-asynchronous-suggestions-beside-brigadier",
                () -> requireEquals(null, AsynchronousSuggestions.of("/smoke give apple -amount ")));
    }

    private void reloadData() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (reloading) {
                reloading = false;
                report.check("reload", () -> {
                    throw new CheckFailure("the data reload did not finish in time");
                });
                finish();
            }
        }, RELOAD_TIMEOUT_TICKS);
        reloading = true;
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "minecraft:reload");
    }

    /** Fires while the reload is still on the stack, so the commands run in the next tick. */
    @EventHandler
    public void onDataReloaded(ServerResourcesReloadedEvent event) {
        if (reloading) {
            reloading = false;
            Bukkit.getScheduler().runTask(plugin, this::checkAfterReload);
        }
    }

    private void checkAfterReload() {
        for (CommandRoute route : routes) {
            checkScenario(route, Scenario.PING, "reload");
        }
        report.check("late-registration-after-reload", () -> {
            requireOnEveryRoute("late word=hello", "smokelate hello");
            requireOutcome("late off", server.run("smoke late off"));
            requireGone("smokelate hello");
        });
        report.check("creation-after-startup-after-reload",
                () -> requireOnEveryRoute("key minecraft:stone", "smokekey minecraft:stone"));
        if (bootstrap != null) {
            bootstrap.runAgain(report, brigadier, "-after-reload");
        }
        finish();
    }

    private void finish() {
        report.finish();
        whenFinished.run();
    }

    private void requireOnEveryRoute(String expectedAnswer, String line) {
        for (CommandRoute route : routes) {
            requireOutcome(expectedAnswer, route.run(line));
        }
    }

    private void requireGone(String line) {
        for (CommandRoute route : routes) {
            Outcome outcome = route.run(line);
            if (outcome.answer() != null || outcome.rejection() == null) {
                throw new CheckFailure("'" + line + "' still exists for " + route.name() + " after its command was unregistered");
            }
        }
    }

    private static void requireOutcome(String expectedAnswer, Outcome outcome) {
        if (outcome.rejection() != null) {
            throw new CheckFailure("rejected: " + outcome.rejection());
        }
        requireEquals(expectedAnswer, outcome.answer());
    }

    private static void requireSuggestions(CommandRoute route, String line, List<String> expected, List<String> unexpected) {
        List<String> suggestions = route.suggest(line);
        if (!suggestions.containsAll(expected) || unexpected.stream().anyMatch(suggestions::contains)) {
            throw new CheckFailure("'" + line + "' suggests " + suggestions + " instead of " + expected);
        }
    }

    private static void requireEquals(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new CheckFailure("expected '" + expected + "' but got '" + actual + "'");
        }
    }
}
