package studio.mevera.imperat;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.velocitypowered.api.command.BrigadierCommand;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.command.CommandSource;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.util.StringUtils;

import java.util.Locale;
import java.util.function.Predicate;

/**
 * A command as Velocity knows it: its name, and one argument for everything behind it. Imperat reads that text itself, so
 * it also answers lines that do not fit the command. Brigadier would refuse them with a message of its own.
 *
 * <p>Players get the {@link #tree() tree} of the command instead, see {@link CommandTreeSender}. Velocity copies the nodes
 * of a command, and the requirement is what every copy has in common with the original. So this object is the requirement,
 * and a node that has it belongs to this command.</p>
 */
final class InternalVelocityCommand<P, S extends VelocityCommandSource> implements Predicate<CommandSource> {

    private static final String ARGUMENTS = "arguments";

    private final VelocityImperat<P, S> imperat;
    private final Command<S> command;

    private final CommandMeta meta;
    private final BrigadierCommand registration;
    private final LiteralCommandNode<CommandSource> tree;

    InternalVelocityCommand(
            VelocityImperat<P, S> imperat,
            Command<S> command,
            CommandManager commandManager,
            VelocityBrigadierManager<S> brigadierManager
    ) {
        this.imperat = imperat;
        this.command = command;
        this.meta = createMeta(commandManager);
        this.registration = createRegistration(brigadierManager);
        this.tree = brigadierManager.describe(command);
    }

    private CommandMeta createMeta(CommandManager commandManager) {
        var builder = commandManager.metaBuilder(command.getName())
                              .plugin(imperat.getPlugin());
        if (command.aliases().isEmpty()) {
            return builder.build();
        }
        return builder.aliases(command.aliases().toArray(new String[0]))
                       .build();
    }

    private BrigadierCommand createRegistration(VelocityBrigadierManager<S> brigadierManager) {
        // Velocity looks commands up in lower case.
        return new BrigadierCommand(LiteralArgumentBuilder.<CommandSource>literal(command.getName().toLowerCase(Locale.ENGLISH))
                .requires(this)
                .executes(context -> execute(context, new String[0]))
                .then(RequiredArgumentBuilder.<CommandSource, String>argument(ARGUMENTS, StringArgumentType.greedyString())
                        .executes(context -> execute(context, StringArgumentType.getString(context, ARGUMENTS).split(" ", -1)))
                        .suggests(brigadierManager.suggestionsFor(command)))
                .build());
    }

    CommandMeta getMeta() {
        return meta;
    }

    BrigadierCommand registration() {
        return registration;
    }

    /** What the command looks like, with everything that only some players may see. */
    LiteralCommandNode<CommandSource> tree() {
        return tree;
    }

    boolean belongsTo(VelocityImperat<?, ?> imperat) {
        return this.imperat == imperat;
    }

    private int execute(CommandContext<CommandSource> context, String[] arguments) {
        imperat.execute(imperat.wrapSender(context.getSource()), command, labelOf(context), arguments);
        return com.mojang.brigadier.Command.SINGLE_SUCCESS;
    }

    /** The name or alias that was typed, as Imperat knows it. */
    static String labelOf(CommandContext<CommandSource> context) {
        return StringUtils.stripNamespace(context.getNodes().get(0).getNode().getName());
    }

    /** Whether the command exists for {@code source}. If not, Velocity leaves the line to the server of the player. */
    @Override
    public boolean test(CommandSource source) {
        imperat.sendTrees();
        return imperat.config().getPermissionChecker().hasPermission(
                imperat.wrapSender(source),
                command
        );
    }

}
