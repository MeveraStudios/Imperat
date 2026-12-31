package studio.mevera.imperat.command.tree;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.util.TypeUtility;

import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The result of resolving an input against a command tree. Carries everything
 * the execution-context drain needs in order to materialise typed values,
 * without having to re-parse the raw input:
 * <ul>
 *   <li>{@link #parsedNodes()} — the chain of nodes the parser took, each one
 *       holding the per-argument {@link ParseResult}s captured during the walk.</li>
 *   <li>{@link #trailingFlagResults()} — flags that appeared after the last
 *       positional/optional token consumed by the chain. Kept on a separate
 *       channel so they can carry parse errors without polluting the tree's
 *       failure-penalty scoring (which is positional-arg sensitive).</li>
 *   <li>{@link #consumedIndex()} — the index (into the raw {@code ArgumentInput})
 *       of the last token any branch of this match consumed. Anything beyond it
 *       is true trailing input and should fail with an invalid-syntax error
 *       unless ignored by greedy-limit or trailing-flag rules.</li>
 * </ul>
 */
public record CommandTreeMatch<S extends CommandSource>(
        @NotNull List<ParsedNode<S>> parsedNodes,
        @NotNull Map<String, ParseResult<S>> trailingFlagResults,
        @NotNull Command<S> command,
        @Nullable CommandPathway<S> pathway,
        int consumedIndex
) {

    public CommandTreeMatch {
        parsedNodes = List.copyOf(parsedNodes);
        trailingFlagResults = Map.copyOf(trailingFlagResults);
    }

    /**
     * Convenience constructor that defaults the trailing-flag channel and
     * consumed-index to "nothing was consumed" — used by the execute path
     * before the additional metadata existed and preserved here so existing
     * callers keep compiling.
     */
    public CommandTreeMatch(
            @NotNull List<ParsedNode<S>> parsedNodes,
            @NotNull Command<S> command,
            @Nullable CommandPathway<S> pathway
    ) {
        this(parsedNodes, Collections.emptyMap(), command, pathway, -1);
    }

    /**
     * Whether an execution can use this match as it is: no value was rejected, every required
     * argument has one, and no input is left over.
     *
     * @param inputSize the number of tokens in the input
     * @since 4.5.0
     */
    @ApiStatus.Internal
    public boolean isComplete(int inputSize) {
        if (pathway == null || leavesInput(inputSize)) {
            return false;
        }
        Set<String> matched = new HashSet<>();
        Set<Argument<S>> applied = Collections.newSetFromMap(new IdentityHashMap<>());
        for (ParsedNode<S> node : parsedNodes) {
            for (ParseResult<S> result : node.getParseResults().values()) {
                if (!applied.add(result.getArgument())) {
                    // Like the execution, which binds an argument to its first result only.
                    continue;
                }
                if (result.getError() != null) {
                    return false;
                }
                if (!result.isFailureScore()) {
                    matched.add(result.getArgument().getName());
                }
            }
        }
        for (ParseResult<S> result : trailingFlagResults.values()) {
            if (result.getError() != null) {
                return false;
            }
        }
        return coversRequiredArguments(matched);
    }

    /**
     * Whether every required argument has a value of its own. The execution looks arguments up by name,
     * so for {@link #isComplete} the argument of a command above, or the name of the subcommand itself,
     * also counts as the value of an argument with the same name; the handler would then get {@code null}.
     *
     * @since 4.5.0
     */
    @ApiStatus.Internal
    public boolean bindsEveryRequiredArgument() {
        if (pathway == null) {
            return false;
        }
        Set<String> bound = new HashSet<>();
        for (ParsedNode<S> node : parsedNodes) {
            if (node.getMainArgument().isCommand() && !passesThrough(node.getMainArgument())) {
                // The pathway of a subcommand does not include what was read before the subcommand.
                bound.clear();
            }
            for (ParseResult<S> result : node.getParseResults().values()) {
                if (!result.isFailureScore() && !result.getArgument().isCommand()) {
                    bound.add(result.getArgument().getName());
                }
            }
        }
        return coversRequiredArguments(bound);
    }

    private boolean coversRequiredArguments(Set<String> names) {
        for (Argument<S> argument : pathway) {
            if (argument.isRequired() && !argument.isCommand() && !argument.isFlag() && !names.contains(argument.getName())) {
                return false;
            }
        }
        return true;
    }

    /** Whether the pathway itself goes through {@code literal}. Pathways that share its node may each have their own instance. */
    private boolean passesThrough(Argument<S> literal) {
        for (Argument<S> argument : pathway) {
            if (argument.isCommand() && argument.getName().equals(literal.getName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the execution gets the value of every flag in the input. Overloads share nodes, so a
     * node may have read a flag that only another overload declares, or declares with another type,
     * and a flag may have been read again after another argument. Flags that belong to a command
     * above the matched one do not count.
     *
     * @since 4.5.0
     */
    @ApiStatus.Internal
    public boolean bindsEveryFlag() {
        if (pathway == null) {
            return false;
        }
        Set<String> bound = new HashSet<>(trailingFlagResults.keySet());
        for (int index = parsedNodes.size() - 1; index >= 0; index--) {
            ParsedNode<S> node = parsedNodes.get(index);
            for (ParseResult<S> result : node.getParseResults().values()) {
                Argument<S> argument = result.getArgument();
                if (argument.isFlag() && !(declares(pathway, argument.asFlagParameter()) && bound.add(argument.getName()))) {
                    return false;
                }
            }
            if (node.getMainArgument().isCommand()) {
                break;
            }
        }
        return true;
    }

    private static <S extends CommandSource> boolean declares(CommandPathway<S> pathway, FlagArgument<S> flag) {
        for (FlagArgument<S> declared : pathway.getFlagExtractor().getRegisteredFlags()) {
            if (declared.getName().equals(flag.getName())) {
                return TypeUtility.matches(declared.inputValueType(), flag.inputValueType());
            }
        }
        return false;
    }

    /**
     * Whether some of the input belongs to no argument. Input after a greedy argument that reached
     * its {@code @Greedy(limit = N)} is ignored on purpose and does not count.
     *
     * @param inputSize the number of tokens in the input
     * @since 4.5.0
     */
    @ApiStatus.Internal
    public boolean leavesInput(int inputSize) {
        return consumedIndex + 1 < inputSize && !endsWithLimitedGreedy();
    }

    private boolean endsWithLimitedGreedy() {
        if (pathway == null) {
            return false;
        }
        for (int index = pathway.size() - 1; index >= 0; index--) {
            Argument<S> argument = pathway.getArgumentAt(index);
            if (argument == null || argument.isFlag() || argument.isCommand()) {
                continue;
            }
            return (argument.isGreedy() || argument.type().isGreedy(argument)) && argument.greedyLimit() > 0;
        }
        return false;
    }

    public static <S extends CommandSource> CommandTreeMatch<S> empty(@NotNull Command<S> command) {
        return new CommandTreeMatch<>(Collections.emptyList(), Collections.emptyMap(), command, null, -1);
    }
}
