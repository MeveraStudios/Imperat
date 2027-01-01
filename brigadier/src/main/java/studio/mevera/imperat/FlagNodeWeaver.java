package studio.mevera.imperat;

import com.mojang.brigadier.tree.CommandNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.function.UnaryOperator;

/**
 * Puts the nodes for flags between the arguments and subcommands of a command.
 *
 * <p>Flags may be typed at every attach point: after the literal of a scope and after each of its arguments. Two nodes
 * stand there behind the arguments and subcommands:</p>
 * <ul>
 *   <li>{@code <switch>} consumes a flag that is complete on its own (a switch, or the inline {@code -name=value} form)
 *   and leads to whatever the attach point leads to.</li>
 *   <li>{@code <flag>} consumes a flag that still needs a value. Its {@code <flag_value>} child redirects to the
 *   {@code <switch>} beside it, since the same may follow after both. If the value of a flag has several tokens, there is
 *   another {@code <flag>} with one node for each of them, and the last one redirects. A node that redirects cannot have
 *   children, so every length of a value has a {@code <flag>} of its own: a flag whose value has one or three tokens fits
 *   two of them, and Brigadier picks the one that the rest of the line fits.</li>
 * </ul>
 *
 * <p>What follows a {@code <switch>} is built anew, for one flag less. A redirect back to the attach point would express the
 * same grammar, but the client only sees plain strings and Brigadier takes a redirecting node as soon as it matches, so
 * every word would read as a switch. A child cycle is not an option either: the client rejects it. A flag is only meant to
 * appear once, so the attach points below a {@code <switch>} only get the nodes for the flags that are left. A full set for
 * each of them would multiply the size of the command with every argument.</p>
 *
 * <p>Once all flags are used, a single {@code <flag>} is left that takes the rest of the line as well. A line can get there
 * with a flag that is unknown or repeated, which is for Imperat to judge. The client also gets there with lines that are
 * fine, since it reads flags, their values and even arguments as whatever takes a word first. If that led to a node with
 * nothing behind it, it would not ask the server for suggestions anymore.</p>
 *
 * <p>Servers copy the tree, once for every path to a node, and bind each redirect to the copy its target has at that
 * moment. The target is therefore added directly before the redirecting node, below all of the same parents. Anything
 * further up is missing from the copies, or an outdated copy without children: Minecraft 26.4 rejects such a command, or
 * whatever follows its {@code <flag_value>}.</p>
 *
 * <p>This relies on nodes that keep the order they are added in, as they do since Brigadier 1.0.18 (Minecraft 1.17).
 * Older versions sort them by name, which puts {@code <flag>} before {@code <switch>}, and a server then drops the redirect
 * from what it sends. A platform that runs with such a version has to send a tree without redirects.</p>
 */
final class FlagNodeWeaver<BS> {

    /** Builds the nodes for the flags of one attach point. */
    interface FlagNodes<BS> {

        /** The flags that this attach point knows. The same flag has the same name at every attach point. */
        Set<String> names();

        /** How many flags can be typed here, including those that a subcommand accepts before its own name. */
        int mostFlags();

        /**
         * Whether there is an argument here that takes the rest of the line for everyone who may use these flags. They get
         * no nodes then, because a client cannot handle both. The attach points that follow still count them.
         */
        boolean areTakenByText();

        CommandNode<BS> createSwitch(String name);

        /** How many tokens the value of a flag can have here. At least one: the value of an unknown flag. */
        SortedSet<Integer> valueLengths();

        /**
         * @param valueLength how many tokens the value has
         * @param afterValue  where the last one of them leads to
         */
        CommandNode<BS> createFlag(String name, int valueLength, CommandNode<BS> afterValue);

        /** What stands for {@code <flag>} once all flags are used: any flag, and the rest of the line. */
        CommandNode<BS> createSurplusFlag(String name);
    }

    private final Map<CommandNode<BS>, FlagNodes<BS>> attachPoints;
    private final UnaryOperator<List<CommandNode<BS>>> finisher;
    private final Map<CommandNode<BS>, Map<UsedFlags, CommandNode<BS>>> woven = new IdentityHashMap<>();

    /**
     * @param attachPoints the nodes after which a scope continues, with the flags it takes there, if any
     * @param finisher     gets all nodes that may follow another one, and returns those that do, in the same order
     */
    FlagNodeWeaver(Map<CommandNode<BS>, FlagNodes<BS>> attachPoints, UnaryOperator<List<CommandNode<BS>>> finisher) {
        this.attachPoints = attachPoints;
        this.finisher = finisher;
    }

    /** A copy of the command {@code root} with flags. {@code root} itself stays as it is. */
    CommandNode<BS> weave(CommandNode<BS> root) {
        return weave(root, UsedFlags.NONE);
    }

    private CommandNode<BS> weave(CommandNode<BS> node, UsedFlags before) {
        FlagNodes<BS> flags = attachPoints.get(node);
        // Between the tokens of one value there are no flags, so nothing is known about them there.
        UsedFlags used = flags == null ? before : before.at(flags);

        var wovenByUsedFlags = woven.computeIfAbsent(node, ignored -> new HashMap<>());
        CommandNode<BS> known = wovenByUsedFlags.get(used);
        if (known != null) {
            return known;
        }
        List<CommandNode<BS>> children = new ArrayList<>();
        node.getChildren().forEach(child -> children.add(weave(child, used)));
        if (flags != null && flags.mostFlags() > 0 && !flags.areTakenByText()) {
            addFlags(node, flags, used, children);
        }
        CommandNode<BS> result = node.createBuilder().build();
        finisher.apply(children).forEach(result::addChild);
        wovenByUsedFlags.put(used, result);
        return result;
    }

    private void addFlags(CommandNode<BS> attachPoint, FlagNodes<BS> flags, UsedFlags used, List<CommandNode<BS>> children) {
        Set<String> taken = NodeLinker.namesOf(children);
        if (used.count() == flags.mostFlags()) {
            children.add(flags.createSurplusFlag(NodeLinker.firstFree("flag", taken::contains)));
            return;
        }
        CommandNode<BS> switchNode = flags.createSwitch(NodeLinker.firstFree("switch", taken::contains));
        UsedFlags oneMore = new UsedFlags(flags.names(), used.count() + 1);
        weave(attachPoint, oneMore).getChildren().forEach(switchNode::addChild);
        children.add(switchNode);
        for (int valueLength : flags.valueLengths()) {
            String name = NodeLinker.firstFree("flag", taken::contains);
            taken.add(name);
            children.add(flags.createFlag(name, valueLength, switchNode));
        }
    }

    /**
     * How many flags the line has at least used so far, if none is repeated.
     *
     * @param known the flags that the last attach point knows; any other used flag belongs to a subcommand that follows it
     */
    private record UsedFlags(Set<String> known, int count) {

        private static final UsedFlags NONE = new UsedFlags(Set.of(), 0);

        /** How many of them the next attach point has to count too: all but those that only the last one knows. */
        private UsedFlags at(FlagNodes<?> next) {
            int unrelated = (int) known.stream().filter(name -> !next.names().contains(name)).count();
            int related = Math.min(count - unrelated, next.mostFlags());
            return related > 0 ? new UsedFlags(next.names(), related) : NONE;
        }
    }
}
