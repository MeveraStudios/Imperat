package studio.mevera.imperat.bukkit.test;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.arguments.ArgumentType;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BaseBrigadierManager;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.command.arguments.Argument;

import java.util.List;
import java.util.Objects;

/** The shared tree builder mounted on a real Brigadier dispatcher, with string-only argument types. */
final class BrigadierHarness {

    private final CommandDispatcher<PlayerMock> dispatcher = new CommandDispatcher<>();

    BrigadierHarness(BukkitImperat<BukkitCommandSource> imperat, String command) {
        var manager = new BaseBrigadierManager<BukkitCommandSource>(imperat) {
            @Override
            public BukkitCommandSource wrapCommandSource(Object source) {
                return imperat.wrapSender(source);
            }

            @Override
            public ArgumentType<?> getArgumentType(Argument<BukkitCommandSource> parameter) {
                return getStringArgType(parameter);
            }
        };
        dispatcher.getRoot().addChild(manager.<PlayerMock>parseCommandIntoNode(
                Objects.requireNonNull(imperat.getCommand(command))));
    }

    /** True when Brigadier consumes the whole line and would run it. */
    boolean accepts(PlayerMock player, String line) {
        ParseResults<PlayerMock> parse = dispatcher.parse(line, player);
        return !parse.getReader().canRead()
                       && parse.getContext().getLastChild().getCommand() != null;
    }

    /** The name of the node that consumes {@code token} when {@code line} is parsed. */
    String nodeConsuming(PlayerMock player, String line, String token) {
        var context = dispatcher.parse(line, player).getContext();
        for (var scope = context; scope != null; scope = scope.getChild()) {
            for (var parsed : scope.getNodes()) {
                if (parsed.getRange().get(line).equals(token)) {
                    return parsed.getNode().getName();
                }
            }
        }
        return null;
    }

    List<String> suggest(PlayerMock player, String line) {
        return dispatcher.getCompletionSuggestions(dispatcher.parse(line, player)).join()
                       .getList().stream().map(suggestion -> suggestion.getText()).toList();
    }
}
