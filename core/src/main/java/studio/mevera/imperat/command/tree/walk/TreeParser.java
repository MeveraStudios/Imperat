package studio.mevera.imperat.command.tree.walk;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.tree.CommandTreeMatch;
import studio.mevera.imperat.command.tree.FlagValueSpans;
import studio.mevera.imperat.command.tree.Node;
import studio.mevera.imperat.command.tree.ParseResult;
import studio.mevera.imperat.command.tree.ParsedNode;
import studio.mevera.imperat.command.tree.RawInputStream;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.util.Patterns;
import studio.mevera.imperat.util.priority.Priority;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Strategy responsible for executing a command tree against raw input — the
 * DFS walk that produces the best-matching {@link CommandTreeMatch}. Extracted
 * from the former {@code SuperCommandTree}.
 *
 * <h3>Failure surfacing</h3>
 *
 * <p>Traversal accumulates candidates and returns only a real parse error
 * when no candidate rescued a branch. Structural misses carry no exception.</p>
 *
 * <ul>
 *   <li>If a parse fails and there is no other branch the walker can try,
 *       the captured error is surfaced immediately — the user sees the
 *       actual rejection reason, not a contextless
 *       {@link studio.mevera.imperat.exception.InvalidSyntaxException}.</li>
 *   <li>If multiple sibling branches exist and at least one produces
 *       candidates, those candidates win and the throws from siblings are
 *       discarded (the alternative succeeded — no need to surface failures
 *       from ones that didn't apply).</li>
 *   <li>If multiple siblings all fail, the walker picks the
 *       <em>most-informative</em> failure as the winner: deepest-consumed
 *       first (the branch that absorbed the most input before choking),
 *       then highest argument-type {@link Priority} (specific types beat
 *       catch-all ones — same ordering used by {@code AmbiguityChecker}
 *       and {@code PriorityList}), then earliest registration order
 *       (deterministic).</li>
 * </ul>
 *
 * <p>The "no siblings" case is just the degenerate "all siblings failed"
 * with N=1 — the only failure trivially wins. Same code path; no special
 * branching.</p>
 *
 * <p>A line with a flag whose value can span different numbers of tokens is walked again when the
 * declared counts leave no complete match; see {@link FlagValueSpans} for the order.</p>
 */
public final class TreeParser<S extends CommandSource> {

    private final Node<S> root;

    public TreeParser(@NotNull Node<S> root) {
        this.root = root;
    }

    static CommandException wrapAsCommandException(Throwable t) {
        if (t instanceof CommandException ce) {
            return ce;
        }
        String message = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
        return new CommandException(message, t);
    }

    public @NotNull CommandTreeMatch<S> execute(ExecutionContext<S> context, @NotNull ArgumentInput input)
            throws CommandException {
        RawInputStream<S> stream = RawInputStream.newStream(context, input);
        FlagValueSpans<S> spans = stream.flagValueSpans();

        Candidate<S> declared = null;
        CommandException failure = null;
        try {
            declared = walk(stream);
        } catch (studio.mevera.imperat.exception.DuplicateFlagException dup) {
            throw dup;
        } catch (CommandException ce) {
            failure = ce;
        }

        if (spans.hasAlternatives() && (declared == null || !toMatch(declared).isComplete(stream.size()))) {
            Candidate<S> alternative = walkAlternatives(stream, declared);
            if (alternative != null) {
                return toMatch(alternative);
            }
        }
        if (failure != null) {
            throw failure;
        }
        return declared == null ? CommandTreeMatch.empty(root.getMainArgument().asCommand()) : toMatch(declared);
    }

    /**
     * Repeats the walk with other token counts for the flag values. Of the matches that use the whole
     * line and bind every flag and required argument, returns the one of the innermost subcommand, and
     * the first one if several are equal. Returns {@code null} to keep the outcome of the declared
     * counts, error included. A repeated flag is reported right away: a value never contains a flag
     * here, so no other count hides the repetition.
     *
     * @param declared the outcome of the declared counts; a match must not leave its subcommand
     */
    private @Nullable Candidate<S> walkAlternatives(
            RawInputStream<S> stream, @Nullable Candidate<S> declared
    ) throws CommandException {
        FlagValueSpans<S> spans = stream.flagValueSpans();
        int highestRank = rank(spans.countSubcommandNames(stream, root), true);
        Candidate<S> match = null;
        spans.tryAlternatives();
        do {
            Candidate<S> found = findWholeLineMatch(stream);
            if (found != null && (match == null || rank(found) > rank(match))) {
                match = found;
            }
        } while ((match == null || rank(match) < highestRank) && spans.next());

        boolean leavesSubcommand = match != null && declared != null
                                           && WalkScoring.commandLiterals(match) < WalkScoring.commandLiterals(declared);
        return leavesSubcommand ? null : match;
    }

    private @Nullable Candidate<S> findWholeLineMatch(RawInputStream<S> stream) throws CommandException {
        List<Candidate<S>> candidates = new ArrayList<>();
        traverseRoot(root, stream.copyAndSetAtIndex(-1), new ArrayList<>(), candidates);

        // A subcommand that is not complete still wins against the commands above it, as in the first walk.
        Candidate<S> best = findBest(candidates, stream.size());
        int depth = best == null ? 0 : WalkScoring.commandLiterals(best);
        return candidates.stream()
                       .filter(candidate -> WalkScoring.commandLiterals(candidate) >= depth)
                       .filter(candidate -> usesWholeLine(toMatch(candidate), stream.size()))
                       .max(Comparator.<Candidate<S>>comparingInt(this::rank)
                                    .thenComparingInt(candidate -> WalkScoring.scoreCandidate(candidate, stream.size())))
                       .orElse(null);
    }

    /** Matches of an inner subcommand rank higher, and then those that run a handler instead of reporting the usage. */
    private int rank(Candidate<S> match) {
        return rank(WalkScoring.commandLiterals(match), match.pathway() != null && match.pathway().isExecutable());
    }

    private int rank(int subcommands, boolean runsHandler) {
        return 2 * subcommands + (runsHandler ? 1 : 0);
    }

    private boolean usesWholeLine(CommandTreeMatch<S> match, int totalTokens) {
        return match.isComplete(totalTokens) && match.bindsEveryRequiredArgument() && match.bindsEveryFlag();
    }

    private @Nullable Candidate<S> walk(RawInputStream<S> stream) throws CommandException {
        List<Candidate<S>> candidates = new ArrayList<>();
        Failed failure = traverseRoot(root, stream, new ArrayList<>(), candidates);
        if (failure != null && candidates.isEmpty()) {
            throw failure.error();
        }

        return findBest(candidates, stream.size());
    }

    private @Nullable Candidate<S> findBest(List<Candidate<S>> candidates, int totalTokens) {
        return candidates.stream()
                       .filter(c -> !WalkScoring.hasUnacceptable(c.chain()))
                       .max(Comparator.comparingInt(c -> WalkScoring.scoreCandidate(c, totalTokens)))
                       .orElse(null);
    }

    private CommandTreeMatch<S> toMatch(Candidate<S> candidate) {
        return new CommandTreeMatch<>(
                candidate.chain(),
                candidate.trailingFlagResults(),
                candidate.command(),
                candidate.pathway(),
                candidate.consumedIndex()
        );
    }

    static boolean isBetterFailure(Failed a, @Nullable Failed b) {
        if (b == null) return true;
        if (a.consumedDepth() != b.consumedDepth()) {
            return a.consumedDepth() > b.consumedDepth();
        }
        // Priority.compareTo orders descending (higher priority is "less"),
        // so a < b means a is higher priority.
        int prioCmp = a.priority().compareTo(b.priority());
        if (prioCmp != 0) {
            return prioCmp < 0;
        }
        return a.registrationIndex() < b.registrationIndex();
    }

    private @Nullable Failed traverse(
            Node<S> node,
            RawInputStream<S> stream,
            List<ParsedNode<S>> path,
            List<Candidate<S>> candidates,
            int siblingIndex
    ) throws CommandException {

        int saved = stream.getRawIndex();
        ParsedNode<S> parsed;
        try {
            parsed = node.parseArgument(stream);
        } catch (studio.mevera.imperat.exception.DuplicateFlagException dup) {
            // Duplicate-flag is always a hard user error and there is no
            // sibling that could rescue (the duplicate is already on the
            // input). Surface immediately.
            throw dup;
        } catch (CommandException ce) {
            // drainLeadingFlags / parseOptionalsAndFlags raised a typed
            // command exception during the node's parse phase. Parse-
            // derived → eligible for direct surfacing if no sibling
            // rescues.
            int depth = stream.getRawIndex() - saved;
            stream.setRawIndex(saved);
            return new Failed(ce, depth, priorityOf(node), siblingIndex);
        } catch (Throwable t) {
            // Unmarked exception (NumberFormatException, IllegalArgumentException,
            // plugin-defined). Parse-derived — the underlying type chose
            // to throw this raw — so wrap as CommandException and surface
            // through the same path as typed failures.
            int depth = stream.getRawIndex() - saved;
            stream.setRawIndex(saved);
            return new Failed(wrapAsCommandException(t), depth, priorityOf(node), siblingIndex);
        }
        if (parsed == null) {
            stream.setRawIndex(saved);
            return null;
        }

        // Main parse stored a failure inside the ParsedNode without
        // throwing (the capture-and-defer path). Parse-derived — same
        // information shape as a thrown CommandException, just delivered
        // via the result map.
        ParseResult<S> mainResult = parsed.getParseResults().get(node.getMainArgument().getName());
        if (mainResult != null && mainResult.isFailureScore() && mainResult.getError() != null) {
            int depth = stream.getRawIndex() - saved;
            stream.setRawIndex(saved);
            return new Failed(
                    wrapAsCommandException(mainResult.getError()),
                    depth, priorityOf(node), siblingIndex
            );
        }

        int before = candidates.size();
        Failed failure = null;
        if (node.readsSubcommandAsOptional(parsed)) {
            // As at the root, the same word may run the subcommand.
            int afterOptionals = stream.getRawIndex();
            stream.setRawIndex(saved);
            ParsedNode<S> upToSubcommand = node.parseUpToSubcommand(stream);
            if (upToSubcommand != null) {
                path.add(upToSubcommand);
                failure = exploreChildren(node, stream, path, candidates, null);
                path.remove(path.size() - 1);
            }
            stream.setRawIndex(afterOptionals);
        }

        path.add(parsed);
        int afterParse = stream.getRawIndex();
        if (node.isLeaf() || !stream.hasNext()) {
            addExecutionCandidates(node, stream, path, candidates, afterParse,
                    !node.isLeaf() || allowsLeafPartialCandidate(node));
        } else {
            failure = exploreChildren(node, stream, path, candidates, failure);
        }
        path.remove(path.size() - 1);
        stream.setRawIndex(saved);
        return candidates.size() == before ? failure : null;
    }

    // Keep registration order for ties. A successful sibling rescues any
    // failures, but other viable branches still participate in scoring.
    private @Nullable Failed exploreChildren(
            Node<S> node, RawInputStream<S> stream, List<ParsedNode<S>> path,
            List<Candidate<S>> candidates, @Nullable Failed best
    ) throws CommandException {
        int before = candidates.size();
        int index = 0;
        for (Node<S> child : node.getChildren()) {
            Failed failure = traverse(child, stream, path, candidates, index++);
            if (failure != null && isBetterFailure(failure, best)) best = failure;
        }
        return candidates.size() == before ? best : null;
    }

    /**
     * Root-node traversal mirrors a non-root node but accounts for the
     * two distinct "shapes" the root can produce candidates in: with no
     * arguments (default pathway, empty input) and with positional
     * optionals/flags drained directly off the root. Both shapes
     * iterate the same children for subcommand dispatch; failures are
     * aggregated across the whole exploration before deciding.
     */
    private @Nullable Failed traverseRoot(
            Node<S> node,
            RawInputStream<S> stream,
            List<ParsedNode<S>> path,
            List<Candidate<S>> candidates
    ) throws CommandException {
        int rootSaved = stream.getRawIndex();
        Failed best = null;

        // Shape 1: bare-root candidate + subcommand exploration.
        ParsedNode<S> rootParsed = ParsedNode.of(node, new HashMap<>());
        path.add(rootParsed);
        addExecutionCandidates(node, stream, path, candidates, rootSaved, false);
        if (!node.isLeaf() && stream.hasNext()) {
            best = exploreChildren(node, stream, path, candidates, best);
        }
        path.remove(path.size() - 1);

        // Shape 2: root-level optionals + subcommand exploration off the
        // post-optionals position.
        stream.setRawIndex(rootSaved);
        Map<String, ParseResult<S>> rootResults = new HashMap<>();
        try {
            node.parseOptionalsAndFlags(stream, rootResults);
        } catch (studio.mevera.imperat.exception.DuplicateFlagException dup) {
            throw dup;
        } catch (CommandException ce) {
            // Root-level parse threw — parse-derived, surface candidate.
            int depth = stream.getRawIndex() - rootSaved;
            stream.setRawIndex(rootSaved);
            Failed failure = new Failed(ce, depth, priorityOf(node), 0);
            return isBetterFailure(failure, best) ? failure : best;
        }
        int afterRootParse = stream.getRawIndex();
        if (!rootResults.isEmpty() || afterRootParse != rootSaved) {
            ParsedNode<S> rootWithOptionals = ParsedNode.of(node, rootResults);
            path.add(rootWithOptionals);
            if (node.isLeaf() || hasExecutableTerminal(node)) {
                addExecutionCandidates(node, stream, path, candidates, afterRootParse, node.isLeaf());
            }
            if (!node.isLeaf() && stream.hasNext()) {
                best = exploreChildren(node, stream, path, candidates, best);
            }
            path.remove(path.size() - 1);
        }
        stream.setRawIndex(rootSaved);
        return best;
    }

    private Priority priorityOf(Node<S> node) {
        Argument<S> main = node.getMainArgument();
        return main == null ? Priority.NORMAL : main.type().getPriority();
    }

    record Failed(CommandException error, int consumedDepth, Priority priority, int registrationIndex) {}

    private boolean allowsLeafPartialCandidate(Node<S> node) {
        if (node.isGreedy() || !node.getOptionalArguments().isEmpty()) {
            return true;
        }
        for (CommandPathway<S> pathway : candidatePathwaysForNode(node)) {
            for (Argument<S> argument : pathway) {
                if (argument.isOptional()) {
                    return true;
                }
            }
        }
        return false;
    }

    private void addExecutionCandidates(
            Node<S> node,
            RawInputStream<S> stream,
            List<ParsedNode<S>> path,
            List<Candidate<S>> candidates,
            int consumedIndex,
            boolean allowPartial
    ) {
        Command<S> terminalCommand = resolveTerminalCommand(path);
        for (CommandPathway<S> pathway : candidatePathwaysForNode(node)) {
            TrailingFlags<S> trailing = consumeRemainingFlags(node, pathway, stream, consumedIndex);
            int consumedWithFlags = trailing.consumedIndex();
            boolean fullyConsumed = consumedWithFlags + 1 >= stream.size();
            if (!allowPartial && stream.hasNext() && !fullyConsumed) {
                continue;
            }

            Command<S> commandScope = executionCommandForPathway(pathway, terminalCommand);
            candidates.add(new Candidate<>(
                    new ArrayList<>(path),
                    trailing.results(),
                    consumedWithFlags,
                    commandScope,
                    pathway,
                    node.isRoot() || !node.getTerminalPathways().isEmpty()
            ));
        }
    }

    List<CommandPathway<S>> candidatePathwaysForNode(Node<S> node) {
        List<CommandPathway<S>> pathways = new ArrayList<>();
        if (node.isRoot()) {
            CommandPathway<S> currentDefault = root.getMainArgument().asCommand().getDefaultPathway();
            addPathwayScope(pathways, currentDefault);
            for (CommandPathway<S> pathway : node.getTerminalPathways()) {
                if (pathway.isDefault() && pathway != currentDefault) {
                    continue;
                }
                addPathwayScope(pathways, pathway);
            }
            return pathways;
        }

        for (CommandPathway<S> pathway : node.getTerminalPathways()) {
            addPathwayScope(pathways, pathway);
        }
        if (pathways.isEmpty()) {
            addPathwayScope(pathways, node.getOriginalPathway());
        }
        return pathways;
    }

    private void addPathwayScope(List<CommandPathway<S>> scopes, @Nullable CommandPathway<S> pathway) {
        if (pathway == null) {
            return;
        }
        for (CommandPathway<S> existing : scopes) {
            if (existing == pathway) {
                return;
            }
        }
        scopes.add(pathway);
    }

    private boolean hasExecutableTerminal(Node<S> node) {
        for (CommandPathway<S> pathway : node.getTerminalPathways()) {
            if (pathway.getMethodElement() != null) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private Command<S> resolveTerminalCommand(List<ParsedNode<S>> path) {
        Command<S> resolved = root.getMainArgument().asCommand();
        for (ParsedNode<S> parsedNode : path) {
            Argument<S> main = parsedNode.getMainArgument();
            if (!main.isCommand()) {
                continue;
            }

            ParseResult<S> parseResult = parsedNode.getParseResults().get(main.getName());
            if (parseResult != null && parseResult.getParsedValue() instanceof Command<?> parsedCommand) {
                resolved = (Command<S>) parsedCommand;
                continue;
            }

            if (!parsedNode.isRoot()) {
                resolved = main.asCommand();
            }
        }
        return resolved;
    }

    Command<S> executionCommandForPathway(CommandPathway<S> pathway, Command<S> terminalCommand) {
        Argument<S> first = pathway.getArgumentAt(0);
        if (first != null && first.isCommand()) {
            return root.getMainArgument().asCommand();
        }
        return terminalCommand;
    }

    /**
     * Walks input from {@code consumedIndex} forward, recognising any
     * registered flags for {@code pathway}. Each recognised flag is
     * materialised into a {@link ParseResult} (using {@link #parseFlagArgument}
     * which delegates to the flag's input type for value flags), so the
     * execution-context drain receives a fully-parsed value with no need for
     * a second pass over raw input.
     */
    private static <S extends CommandSource> boolean isRegisteredFlag(CommandPathway<S> pathway, String token) {
        if (!Patterns.isInputFlag(token)) {
            return false;
        }
        try {
            return !pathway.getFlagExtractor().extract(token).isEmpty();
        } catch (CommandException notAFlagHere) {
            return false;
        }
    }

    private TrailingFlags<S> consumeRemainingFlags(
            Node<S> node, CommandPathway<S> pathway, RawInputStream<S> stream, int consumedIndex
    ) {
        RawInputStream<S> remaining = stream.copyAndSetAtIndex(consumedIndex);
        Map<String, ParseResult<S>> results = null;
        int lastConsumed = consumedIndex;

        while (remaining.hasNext()) {
            String raw = remaining.next();
            if (!Patterns.isInputFlag(raw)) {
                break;
            }

            Set<FlagArgument<S>> extracted;
            try {
                extracted = pathway.getFlagExtractor().extract(raw);
            } catch (CommandException ignored) {
                break;
            }
            if (extracted.isEmpty()) {
                break;
            }

            // An empty result for a value flag means "value missing"; parseFlagArgument reports it.
            int flagIndex = remaining.getRawIndex();
            String inline = Patterns.inlineFlagValue(raw);
            // The value of --name=value is in the flag token, nothing behind it belongs to the flag.
            List<String> valueTokens = inline != null
                    ? List.of(inline)
                    : studio.mevera.imperat.command.tree.FlagValueDrain.drain(
                            remaining, extracted, node, token -> isRegisteredFlag(pathway, token));

            if (results == null) {
                results = new LinkedHashMap<>();
            }
            for (FlagArgument<S> flag : extracted) {
                results.put(flag.getName(), parseFlagArgument(flag, raw, valueTokens, flagIndex, remaining));
            }
            lastConsumed = remaining.getRawIndex();
        }

        return new TrailingFlags<>(
                lastConsumed,
                results == null ? Collections.emptyMap() : results
        );
    }

    private ParseResult<S> parseFlagArgument(
            FlagArgument<S> flag,
            String rawFlagInput,
            @NotNull List<String> valueTokens,
            int flagIndex,
            RawInputStream<S> inputStream
    ) {
        if (flag.isSwitch()) {
            return ParseResult.of(flag, rawFlagInput, true, null);
        }

        String joined = studio.mevera.imperat.command.tree.FlagValueDrain.join(valueTokens);
        if (valueTokens.isEmpty()) {
            return ParseResult.failedParse(flag, joined, studio.mevera.imperat.command.tree.FlagValueDrain.missingValue(flag));
        }

        var inputType = flag.flagData().inputType();
        if (inputType == null) {
            return ParseResult.failedParse(flag, joined, new IllegalStateException("Missing input type for value flag"));
        }
        try {
            var parsed = inputStream.flagValueSpans().parse(
                    inputType,
                    flag,
                    studio.mevera.imperat.command.tree.FlagValueDrain.cursor(inputStream, flagIndex, valueTokens)
            );
            return ParseResult.parsed(flag, joined, parsed.value(), parsed.attempt());
        } catch (Throwable error) {
            return ParseResult.of(flag, joined, null, error);
        }
    }

    /**
     * Trailing-flag parse output. Carried separately from the main candidate
     * chain so that the failure-penalty in scoring (which is positional-arg
     * sensitive) does not unfairly penalise a candidate whose owner pathway
     * uniquely accepts the flag — error reporting for malformed flag values
     * is handled at drain time instead.
     */
    private record TrailingFlags<S extends CommandSource>(
            int consumedIndex,
            Map<String, ParseResult<S>> results
    ) {

    }
}
