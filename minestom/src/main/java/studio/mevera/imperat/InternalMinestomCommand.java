package studio.mevera.imperat;

import static studio.mevera.imperat.SyntaxDataLoader.loadExecutor;

import net.minestom.server.command.builder.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.tree.Node;
import studio.mevera.imperat.permissions.PermissionHolder;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

final class InternalMinestomCommand<S extends MinestomCommandSource> extends Command {

    MinestomImperat<S> imperat;
    studio.mevera.imperat.command.Command<S> imperatCommand;

    InternalMinestomCommand(MinestomImperat<S> imperat, studio.mevera.imperat.command.Command<S> imperatCommand) {
        this(imperat, imperatCommand, Set.of());
    }

    /** @param path the names of the subcommands up to this one, which is empty for a root command */
    private InternalMinestomCommand(
            MinestomImperat<S> imperat, studio.mevera.imperat.command.Command<S> imperatCommand, Set<String> path
    ) {
        super(imperatCommand.getName(), imperatCommand.aliases().toArray(new String[0]));
        this.imperat = imperat;
        this.imperatCommand = imperatCommand;

        this.setCondition(
                (sender, _) -> imperat.config().getPermissionChecker().hasPermission(
                        imperat.wrapSender(sender),
                        imperatCommand
                )
        );

        this.setDefaultExecutor(loadExecutor(imperat));

        Set<String> subcommands = new HashSet<>();
        List<studio.mevera.imperat.command.Command<S>> behindArguments = new ArrayList<>();
        // has a subcommand once per alias
        for (var sub : new LinkedHashSet<>(imperatCommand.getSubCommands())) {
            if (pathTo(sub).size() > 1) {
                behindArguments.add(sub);
                continue;
            }
            Set<String> subPath = new HashSet<>(path);
            subPath.add(sub.getName());
            addSubcommand(new InternalMinestomCommand<>(imperat, sub, subPath));

            subcommands.add(sub.getName());
            subcommands.addAll(sub.aliases());
        }

        var syntaxes = new SyntaxTree(imperat, path, subcommands);
        for (var usage : imperatCommand.getDedicatedPathways()) {
            syntaxes.add(List.of(usage), usage.getArguments(), hasFlags(usage));
        }
        behindArguments.forEach(sub -> addBehindArguments(syntaxes, sub, List.of()));
        syntaxes.publish(this, loadExecutor(imperat));
    }

    /**
     * A subcommand of Minestom can only follow its parent, so one that is attached to an argument becomes a syntax.
     *
     * @param parents the subcommands that it follows, without the one that Minestom knows
     */
    private void addBehindArguments(SyntaxTree syntaxes, studio.mevera.imperat.command.Command<S> sub, List<PermissionHolder> parents) {
        List<Argument<S>> path = pathTo(sub);
        List<PermissionHolder> holders = with(parents, sub);
        syntaxes.add(holders, path, hasFlags(sub.getDefaultPathway()));
        for (var usage : sub.getDedicatedPathways()) {
            var arguments = Stream.concat(path.stream(), usage.getArguments().stream()).toList();
            syntaxes.add(with(holders, usage), arguments, hasFlags(usage));
        }
        new LinkedHashSet<>(sub.getSubCommands()).forEach(nested -> addBehindArguments(syntaxes, nested, holders));
    }

    private static List<PermissionHolder> with(List<PermissionHolder> holders, PermissionHolder next) {
        return Stream.concat(holders.stream(), Stream.of(next)).toList();
    }

    private static boolean hasFlags(CommandPathway<?> usage) {
        return !usage.getFlagExtractor().getRegisteredFlags().isEmpty();
    }

    /** What has to be typed behind this command to get to {@code sub}, including {@code sub} itself. */
    private List<Argument<S>> pathTo(studio.mevera.imperat.command.Command<S> sub) {
        List<Argument<S>> path = new ArrayList<>();
        for (Node<S> node = sub.tree().rootNode(); node.getMainArgument() != imperatCommand; node = node.getParent()) {
            path.addFirst(node.getMainArgument());
            if (node.getParent() == null) {
                // also belongs to another command, which was added last
                return List.of(sub);
            }
        }
        return path;
    }

}
