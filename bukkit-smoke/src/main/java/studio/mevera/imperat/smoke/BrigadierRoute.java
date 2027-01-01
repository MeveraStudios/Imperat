package studio.mevera.imperat.smoke;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.smoke.SmokeReport.CheckFailure;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Runs the nodes in the server's Brigadier dispatcher directly, without the command map and the events around it.
 *
 * <p>The dispatcher that Paper's API hands out can look up commands but not parse a line. The command's node is
 * therefore mounted on a dispatcher of our own: the node, its argument types and the source are the server's.</p>
 */
final class BrigadierRoute implements CommandRoute {

    private final ServerRoute serverRoute;
    private final Answers answers;
    private @Nullable CommandDispatcher<CommandSourceStack> serverDispatcher;
    private @Nullable CommandSourceStack console;

    BrigadierRoute(ServerRoute serverRoute, Answers answers) {
        this.serverRoute = serverRoute;
        this.answers = answers;
    }

    /** Paper only gives access to its dispatcher during this event, which every data reload fires again. */
    void listen(JavaPlugin plugin) {
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            serverDispatcher = event.registrar().getDispatcher();
            console = null;
        });
    }

    @Override
    public @NotNull String name() {
        return "brigadier";
    }

    @Override
    public @NotNull Outcome run(@NotNull String line) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcherFor(line);
        CommandSourceStack source = console();
        answers.clear();
        try {
            dispatcher.execute(ServerParsing.parse(dispatcher, line, source));
            return new Outcome(answers.last(), null);
        } catch (CommandSyntaxException e) {
            return new Outcome(answers.last(), e.getMessage());
        }
    }

    @Override
    public @NotNull List<String> suggest(@NotNull String line) {
        return suggestions(line).stream().map(Suggestion::getText).toList();
    }

    /** What the client shows beside each completion of {@code line} that has a tooltip. */
    @NotNull Map<String, String> tooltips(@NotNull String line) {
        return suggestions(line).stream().filter(suggestion -> suggestion.getTooltip() != null)
                       .collect(Collectors.toMap(Suggestion::getText, suggestion -> suggestion.getTooltip().getString()));
    }

    private List<Suggestion> suggestions(String line) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcherFor(line);
        ParseResults<CommandSourceStack> parsed = ServerParsing.parse(dispatcher, line, console());
        return dispatcher.getCompletionSuggestions(parsed).join().getList();
    }

    /**
     * Whether a player with the permissions of the console sees the subcommand: Paper only sends the nodes a player may
     * use. The server's own suggestions do not tell, because Paper 1.21.4 suggests subcommands without that check.
     */
    boolean showsSubcommand(@NotNull String command, @NotNull String subcommand) {
        CommandNode<CommandSourceStack> parent = serverDispatcher().getRoot().getChild(command);
        CommandNode<CommandSourceStack> node = parent != null ? parent.getChild(subcommand) : null;
        if (node == null) {
            throw new CheckFailure("the server has no command '" + command + " " + subcommand + "'");
        }
        return node.canUse(console());
    }

    /** {@link #positionsWithSeveralQuestions(CommandNode, Object)} for a player with the permissions of the console. */
    @NotNull List<String> positionsWithSeveralQuestions(@NotNull String command) {
        CommandNode<CommandSourceStack> node = serverDispatcher().getRoot().getChild(command);
        if (node == null) {
            throw new CheckFailure("the server has no command '" + command + "'");
        }
        return positionsWithSeveralQuestions(node, console());
    }

    /**
     * The names of the nodes after which {@code source} sees more than one argument that the server completes. A client can
     * only ask for one of them at a time, and shows nothing if there are more.
     */
    static <S> @NotNull List<String> positionsWithSeveralQuestions(@NotNull CommandNode<S> command, @NotNull S source) {
        List<String> names = new ArrayList<>();
        Set<CommandNode<S>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<CommandNode<S>> next = new ArrayDeque<>();
        next.add(command);
        while (!next.isEmpty()) {
            CommandNode<S> node = next.remove();
            if (!visited.add(node)) {
                continue;
            }
            List<CommandNode<S>> visible = node.getChildren().stream().filter(child -> child.canUse(source)).toList();
            if (visible.stream().filter(BrigadierRoute::asksServer).count() > 1) {
                names.add(node.getName());
            }
            next.addAll(visible);
        }
        return names;
    }

    private static boolean asksServer(CommandNode<?> node) {
        return node instanceof ArgumentCommandNode<?, ?> argument && argument.getCustomSuggestions() != null;
    }

    private CommandDispatcher<CommandSourceStack> dispatcherFor(String line) {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        CommandNode<CommandSourceStack> command = serverDispatcher().getRoot().getChild(line.split(" ", 2)[0]);
        if (command != null) {
            dispatcher.getRoot().addChild(command);
        }
        return dispatcher;
    }

    private CommandDispatcher<CommandSourceStack> serverDispatcher() {
        if (serverDispatcher == null) {
            throw new CheckFailure("the server has not published its commands yet");
        }
        return serverDispatcher;
    }

    /** The console as Paper passes it to Brigadier commands. Imperat keeps it on the source of a command. */
    private CommandSourceStack console() {
        if (console == null) {
            serverRoute.run(Scenario.PING.line());
            BukkitCommandSource source = answers.lastSource();
            if (source == null || !(source.stack() instanceof CommandSourceStack stack)) {
                throw new CheckFailure("Imperat did not get the command from Brigadier");
            }
            console = stack;
        }
        return console;
    }
}
