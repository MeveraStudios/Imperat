package studio.mevera.imperat.command.tree;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.CommandArgument;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.command.flags.FlagExtractor;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.util.Patterns;
import studio.mevera.imperat.util.TypeWrap;
import studio.mevera.imperat.util.priority.Prioritizable;
import studio.mevera.imperat.util.priority.Priority;
import studio.mevera.imperat.util.priority.PriorityList;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A node is made of the MAIN REQUIRED argument its based on, additional optional args afterward, and flags
 * INSTEAD OF HAVING a node for every argument.
 * @param <S> the command source
 */
public sealed class Node<S extends CommandSource> implements Prioritizable permits ParsedNode {

    /*
     * The required argument this node is based on
     */
    final Argument<S> main;
    private final @Nullable Command<?> literal;

    /**
     * List of optional arguments within this node
     */
    final List<Argument<S>> optionals;

    /**
     * The map of flags for this node.
     */
    final FlagExtractor<S> flags;
    final PriorityList<Node<S>> children = new PriorityList<>();
    final List<CommandPathway<S>> terminalPathways = new ArrayList<>();
    final @NotNull CommandPathway<S> originalPathway;
    @Nullable Node<S> parent;

    Node(@Nullable Node<S> parent, @NotNull CommandPathway<S> originalPathway, Argument<S> main, List<Argument<S>> optionals) {
        this.parent = parent;
        this.originalPathway = originalPathway;
        this.main = main;
        this.literal = main instanceof Command<?> command
                && main.type() instanceof CommandArgument<?> ? command : null;
        this.optionals = optionals;
        this.flags = originalPathway.getFlagExtractor();
    }

    Node(@Nullable Node<S> parent, @NotNull CommandPathway<S> originalPathway, Argument<S> main) {
        this(parent, originalPathway, main, new ArrayList<>());
    }

    Node(Node<S> delegate) {
        this.parent = delegate.parent;
        this.originalPathway = delegate.originalPathway;
        this.main = delegate.main;
        this.literal = delegate.literal;
        this.optionals = delegate.optionals;
        this.flags = delegate.flags;
    }

    public @Nullable Node<S> getParent() {
        return parent;
    }

    public boolean isRoot() {
        return getParent() == null;
    }

    public boolean isLeaf() {
        return children.isEmpty();
    }

    public @NotNull CommandPathway<S> getOriginalPathway() {
        return originalPathway;
    }

    public @NotNull List<CommandPathway<S>> getTerminalPathways() {
        return List.copyOf(terminalPathways);
    }

    void addTerminalPathway(@NotNull CommandPathway<S> pathway) {
        for (CommandPathway<S> existing : terminalPathways) {
            if (existing == pathway) {
                return;
            }
        }
        terminalPathways.add(pathway);
    }

    /**
     * Remembers what this node and everything below it holds.
     *
     * @return drops whatever was added since, when run
     */
    Runnable snapshot() {
        int optionalCount = optionals.size();
        int pathwayCount = terminalPathways.size();
        List<Node<S>> knownChildren = children.toList();
        List<Runnable> below = knownChildren.stream().map(Node::snapshot).toList();
        return () -> {
            optionals.subList(optionalCount, optionals.size()).clear();
            terminalPathways.subList(pathwayCount, terminalPathways.size()).clear();
            for (Node<S> child : children.toList()) {
                if (!knownChildren.contains(child)) {
                    children.remove(child);
                }
            }
            below.forEach(Runnable::run);
        };
    }

    public boolean isExecutable() {
        return !terminalPathways.isEmpty();
    }

    /**
     * Parses this node against the given input stream. Advances the stream
     * by the number of tokens consumed by this node (main + optionals + flags).
     * Caller is responsible for snapshotting the stream (via {@link RawInputStream#copy()}
     * or {@link RawInputStream#getRawIndex()}) before calling if backtracking is needed.
     *
     * @return a {@link ParsedNode} wrapping this node + per-argument {@link ParseResult}s,
     *         or {@code null} if this node's main argument failed with an UNACCEPTABLE score.
     */
    @Nullable
    public ParsedNode<S> parseArgument(RawInputStream<S> inputStream) throws CommandException {
        return parseArgument(inputStream, false);
    }

    /**
     * Like {@link #parseArgument(RawInputStream)}, but leaves the name of a subcommand of this node to the subcommand
     * instead of reading it as an optional argument.
     */
    @ApiStatus.Internal
    public @Nullable ParsedNode<S> parseUpToSubcommand(RawInputStream<S> inputStream) throws CommandException {
        return parseArgument(inputStream, true);
    }

    /** Whether {@code parsed}, read from this node, has an optional argument that begins with the name of a subcommand. */
    @ApiStatus.Internal
    public boolean readsSubcommandAsOptional(@NotNull ParsedNode<S> parsed) {
        for (Argument<S> optional : optionals) {
            ParseResult<S> result = parsed.getParseResults().get(optional.getName());
            if (result != null && result.getArgument() == optional && isSubcommandName(firstWord(result.getInput()))) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable String firstWord(@Nullable String input) {
        int end = input == null ? -1 : input.indexOf(' ');
        return end < 0 ? input : input.substring(0, end);
    }

    /** Whether {@code word} is the name of a subcommand right below this node. */
    @ApiStatus.Internal
    public boolean isSubcommandName(@Nullable String word) {
        if (word != null) {
            for (Node<S> child : children) {
                if (child.literal != null && child.literal.hasName(word)) {
                    return true;
                }
            }
        }
        return false;
    }

    private @Nullable ParsedNode<S> parseArgument(RawInputStream<S> inputStream, boolean upToSubcommand) throws CommandException {
        // A leading flag can change which token the literal consumes. Leave those
        // paths (and custom command types) to the full parser.
        if (literal != null && inputStream.hasNext()) {
            String token = inputStream.next();
            inputStream.backward();
            if (!token.startsWith("-") && !literal.hasName(token)) {
                return null;
            }
        }
        Map<String, ParseResult<S>> parseResultMap = new HashMap<>();

        // Drain registered flags appearing BEFORE the main positional so
        // patterns like `docker run -d --rm <image>` bind flags first and
        // leave only the positional token(s) for the required main arg.
        // Without this pre-drain, a String main would happily consume `-d`
        // as its value and the trailing positional becomes orphaned.
        drainLeadingFlags(inputStream, parseResultMap);

        // Threaded {@code parseResultMap} so that registered flags appearing
        // inside a greedy main argument's span are extracted into the result
        // map instead of being slurped into the greedy buffer. Non-greedy mains
        // consume a fixed token count and never see flag tokens.
        ParseResult<S> mainParsedResult = this.parseArgument(main, inputStream, parseResultMap);
        if (mainParsedResult.isUnAcceptableScore()) {
            return null;
        }
        parseResultMap.put(main.getName(), mainParsedResult);

        parseOptionalsAndFlags(inputStream, parseResultMap, upToSubcommand);
        return new ParsedNode<>(this, parseResultMap);
    }

    private void drainLeadingFlags(RawInputStream<S> inputStream, Map<String, ParseResult<S>> sink) throws CommandException {
        // Nothing of this node is read yet, so its siblings can still follow the flags.
        Node<S> position = parent == null ? this : parent;
        while (inputStream.hasNext()) {
            String peek = inputStream.next();
            if (!Patterns.isInputFlag(peek)) {
                inputStream.backward();
                return;
            }
            if (!tryExtractInlineFlag(peek, inputStream, position, sink)) {
                // Token looks like a flag but is not registered for this
                // pathway — hand it back; the main arg may still parse it
                // (e.g. a literal that starts with `-`).
                inputStream.backward();
                return;
            }
        }
    }

    /**
     * Consumes the trailing optionals and inline flags this node owns. Stops as soon
     * as a non-flag token has no remaining optional to bind to (so children can
     * still pick it up). Used by {@link #parseArgument(RawInputStream)} for normal
     * nodes and by the tree directly for the synthetic root traversal.
     *
     * <p>Optional binding is strict positional: the first optional that
     * cannot type-parse the next token causes the loop to exit, leaving
     * remaining tokens for children/siblings. Skipped optionals get
     * defaulted by the execution-context drain. Middle-positioned optionals
     * are not supported — pathway construction enforces tail-only optionals.</p>
     */
    public void parseOptionalsAndFlags(RawInputStream<S> inputStream, Map<String, ParseResult<S>> parseResultMap) throws CommandException {
        parseOptionalsAndFlags(inputStream, parseResultMap, false);
    }

    private void parseOptionalsAndFlags(
            RawInputStream<S> inputStream, Map<String, ParseResult<S>> parseResultMap, boolean upToSubcommand
    ) throws CommandException {
        int optionalCursor = 0;
        while (inputStream.hasNext()) {
            String peek = inputStream.next();
            if (Patterns.isInputFlag(peek)) {
                try {
                    var extracted = extractFlagFromAnyPathway(peek);
                    if (!extracted.isEmpty()) {
                        String inline = Patterns.inlineFlagValue(peek);
                        List<String> valueTokens;
                        int valueStart = inline != null ? -1 : inputStream.getRawIndex() + 1;
                        if (inline != null) {
                            // `--name=value` / `-n=value` form: the value is
                            // already in the flag token, no stream drain needed.
                            valueTokens = List.of(inline);
                        } else {
                            valueTokens = FlagValueDrain.drain(inputStream, extracted, this, this::isRegisteredFlag);
                        }
                        for (var extractedFlag : extracted) {
                            String key = extractedFlag.getName();
                            if (parseResultMap.containsKey(key)) {
                                throw new studio.mevera.imperat.exception.DuplicateFlagException(key);
                            }
                            parseResultMap.put(
                                    key,
                                    this.parseFlagArgument(extractedFlag, peek, valueTokens, valueStart, inputStream)
                            );
                        }
                        continue;
                    }
                } catch (studio.mevera.imperat.exception.DuplicateFlagException dup) {
                    // Hard user error — propagate, don't fall back to "treat as positional".
                    throw dup;
                } catch (CommandException ignored) {
                    // Not a registered flag for this pathway: treat as normal token.
                }
                inputStream.backward();
            } else {
                inputStream.backward();
            }

            if (optionalCursor >= optionals.size() || upToSubcommand && isSubcommandName(peek)) {
                // No optional left to bind: hand the token back to children/siblings.
                break;
            }

            int beforeProbe = inputStream.getRawIndex();
            Argument<S> head = optionals.get(optionalCursor);
            // Takes the flags inside greedy text. They only count if the text does.
            Map<String, ParseResult<S>> withFlags = new HashMap<>(parseResultMap);
            ParseResult<S> headResult = this.parseArgument(head, inputStream, withFlags);

            if (!headResult.isFailureScore() || head.isCommand()) {
                parseResultMap.putAll(withFlags);
                parseResultMap.put(head.getName(), headResult);
                optionalCursor++;
                continue;
            }

            // Head failed type-parse. Record the failed result before
            // resetting/breaking so the tree walker has access to the
            // captured error — without this the failure vanishes and the
            // dispatcher only sees a generic InvalidSyntax even though
            // the parse rejection has a specific reason.
            // Strict positional binding still leaves the token for
            // children/siblings to attempt — they may succeed and
            // produce a clean candidate that outranks this failed one.
            parseResultMap.put(head.getName(), headResult);
            inputStream.setRawIndex(beforeProbe);
            break;
        }
    }

    private ParseResult<S> parseFlagArgument(
            FlagArgument<S> flag,
            String rawFlagInput,
            @NotNull List<String> valueTokens,
            int valueStart,
            RawInputStream<S> inputStream
    ) {
        if (flag.isSwitch()) {
            return ParseResult.of(flag, rawFlagInput, true, null);
        }

        String joined = FlagValueDrain.join(valueTokens);
        if (valueTokens.isEmpty()) {
            return ParseResult.failedParse(flag, joined, FlagValueDrain.missingValue(flag));
        }

        var inputType = flag.flagData().inputType();
        if (inputType == null) {
            return ParseResult.failedParse(flag, joined, new IllegalStateException("Missing input type for value flag"));
        }
        try {
            var parsed = inputStream.flagValueSpans().parse(
                    inputType,
                    flag,
                    FlagValueDrain.cursor(inputStream, valueStart, valueTokens)
            );
            return ParseResult.parsed(flag, joined, parsed.value(), parsed.attempt());
        } catch (Throwable error) {
            return ParseResult.of(flag, joined, null, error);
        }
    }

    private ParseResult<S> parseArgument(Argument<S> argument, RawInputStream<S> inputStream) throws CommandException {
        return parseArgument(argument, inputStream, null);
    }

    /**
     * Single-argument parse helper.
     *
     * <p>When {@code argument} is greedy and {@code flagSink} is non-null,
     * registered flags encountered inside the greedy span are extracted into
     * {@code flagSink} instead of being appended to the greedy buffer. This is
     * how the tree preserves the legacy "greedy slurps everything except
     * registered flags" semantics that used to be re-derived by the second-pass
     * {@code resolveInputFlags} in the execution-context drain.</p>
     *
     * <p>{@code flagSink} is {@code null} when this is a probe parse (used by
     * {@link #parseOptionalsAndFlags} to test downstream optionals); probes
     * must not produce side effects.</p>
     */
    /**
     * Hands the argument's type a {@link Cursor} over the tokens the tree has
     * allocated to it, then commits the cursor's actual consumption back to
     * {@code inputStream}.
     *
     * <p>Three-tier token budget dispatch by argument shape:
     * <ul>
     *   <li><b>Tier 1 — Simple ({@link SimpleArgumentType}).</b> Fixed token
     *       count from {@link ArgumentType#getNumberOfParametersToConsume}.
     *       Pre-collected via {@link #collectFixedTokens}.</li>
     *   <li><b>Tier 2 — Greedy.</b> {@link #collectGreedyTokens} applies
     *       reservation, type-discrimination yield, and inline flag
     *       extraction. Type expected to consume the full budget.</li>
     *   <li><b>Tier 3 — Complex.</b> Any custom {@link ArgumentType} that is
     *       neither Simple nor Greedy. The framework drains all remaining
     *       tokens into the budget via {@link #collectComplexTokens} and lets
     *       the type's {@link ArgumentType#parse} consume an
     *       implementation-defined prefix; the cursor's post-parse position
     *       is the authoritative consumption count.</li>
     * </ul></p>
     *
     * <p>Rollback policy:
     * <ul>
     *   <li>On a thrown {@link Throwable}: roll {@code inputStream} fully back
     *       to its position before this method ran.</li>
     *   <li>On success for Tier 1 / Tier 3: roll {@code inputStream} forward
     *       by exactly {@code cursor.position()} tokens, returning the unused
     *       budget suffix to the stream for downstream arguments.</li>
     *   <li>On success for Tier 2 (greedy): leave {@code inputStream} where
     *       greedy pre-collection placed it — drain semantics imply the type
     *       owned the full budget.</li>
     * </ul></p>
     */
    private ParseResult<S> parseArgument(
            Argument<S> argument,
            RawInputStream<S> inputStream,
            @Nullable Map<String, ParseResult<S>> flagSink
    ) throws CommandException {
        int beforeIndex = inputStream.getRawIndex();
        boolean greedy = isGreedyArgument(argument);
        boolean complex = !greedy && isComplexArgument(argument);
        List<String> tokens;
        boolean followEachOther = true;
        if (greedy) {
            GreedyTokens collected = collectGreedyTokens(argument, inputStream, flagSink);
            tokens = collected.tokens();
            followEachOther = collected.followEachOther();
        } else if (complex) {
            tokens = collectComplexTokens(inputStream);
        } else {
            tokens = collectFixedTokens(argument, inputStream);
        }

        if (tokens.isEmpty()) {
            inputStream.setRawIndex(beforeIndex);
            if (argument.isCommand()) {
                return ParseResult.unacceptableParse(argument, "", new IndexOutOfBoundsException());
            }
            return ParseResult.failedParse(argument, "", null);
        }

        Cursor<S> rootCursor = followEachOther
                                       ? inputStream.cursor(beforeIndex + 1, beforeIndex + 1 + tokens.size())
                                       : Cursor.of(inputStream.getContext(), tokens);
        Cursor<S> probe = rootCursor.snapshot();

        try {
            inputStream.flagValueSpans().rejectSubcommandName(inputStream, beforeIndex + 1, this, argument);
            var parsed = inputStream.flagValueSpans().parse(argument.type(), argument, probe);
            rootCursor.commitFrom(probe);

            int consumedTokenCount = probe.position();
            if (inputStream.flagValueSpans().isTryingAlternatives()) {
                rejectFlagsOfOverloads(argument, tokens.subList(0, consumedTokenCount), inputStream.flagValueSpans());
            }
            if (!greedy) {
                // Tier 1 / Tier 3: roll inputStream forward by exactly the
                // tokens the type consumed; unused budget tokens flow back to
                // the stream for the next argument. (Greedy / Tier 2 keeps
                // its pre-collected position — drain semantics.)
                inputStream.setRawIndex(beforeIndex + consumedTokenCount);
            }

            String consumedInput = inputOf(argument, rootCursor, consumedTokenCount);
            return ParseResult.parsed(argument, consumedInput, parsed.value(), parsed.attempt());
        } catch (Throwable error) {
            // Don't roll inputStream back — the budget tokens *were* allocated
            // to this argument, the type just failed to parse them. Mirrors
            // the legacy behaviour where a failed parse still committed the
            // pre-joined input span; the candidate is admitted with a failure
            // ParseResult and the drain re-throws the typed error so users
            // can register exception handlers for it.
            String attemptedInput = inputOf(argument, rootCursor, tokens.size());
            if (argument.isCommand()) {
                return ParseResult.unacceptableParse(argument, attemptedInput, error);
            }
            return ParseResult.of(argument, attemptedInput, null, error);
        }
    }

    /** The first {@code tokenCount} tokens of {@code cursor} the way the type of {@code argument} reads them. */
    private String inputOf(Argument<S> argument, Cursor<S> cursor, int tokenCount) {
        return argument.type().readsTextAsTyped(argument) ? cursor.textAsTyped(0, tokenCount) : cursor.slice(0, tokenCount);
    }

    /**
     * What a greedy argument gets of the line.
     *
     * @param followEachOther whether these are the next tokens of the line, without a flag that was taken out before or
     *                        between them
     */
    private record GreedyTokens(List<String> tokens, boolean followEachOther) {

    }

    /**
     * Greedy budget collection. Pulls tokens from {@code inputStream} subject
     * to:
     * <ul>
     *   <li>The argument's {@code @Greedy(limit = N)} cap.</li>
     *   <li>Reservation for downstream required arguments when the next one
     *       cannot discriminate by type (string-shaped).</li>
     *   <li>Type-discrimination yield when the next arg is a non-String type
     *       that accepts a token.</li>
     *   <li>Inline registered flag extraction into {@code flagSink} (when
     *       non-null). Flag tokens advance the stream but are not added to the
     *       greedy budget.</li>
     * </ul>
     */
    private GreedyTokens collectGreedyTokens(
            Argument<S> argument,
            RawInputStream<S> inputStream,
            @Nullable Map<String, ParseResult<S>> flagSink
    ) throws CommandException {
        int limit = argument.greedyLimit();
        Argument<S> nextDownstream = nextDiscriminatingArgument();
        boolean nextCanDiscriminate = canDiscriminate(nextDownstream);
        int effectiveLimit = limit;
        if (nextDownstream != null && !nextCanDiscriminate) {
            int reserve = countReservedRawsForDownstream();
            int rawsAvailable = inputStream.size() - (inputStream.getRawIndex() + 1);
            int maxByReserve = rawsAvailable - reserve;
            effectiveLimit = limit > 0 ? Math.min(limit, maxByReserve) : maxByReserve;
            effectiveLimit = Math.max(effectiveLimit, 1);
        }

        int expectedIndex = inputStream.getRawIndex() + 1;
        boolean followEachOther = true;
        List<String> collected = new ArrayList<>();
        while (inputStream.hasNext()) {
            if (effectiveLimit > 0 && collected.size() >= effectiveLimit) {
                break;
            }
            String peek = inputStream.next();
            if (flagSink != null && Patterns.isInputFlag(peek)
                        && tryExtractInlineFlag(peek, inputStream, this, flagSink)) {
                continue;
            }
            if (!collected.isEmpty()
                        && nextCanDiscriminate
                        && matchesParameterType(inputStream.getContext(), nextDownstream, peek)) {
                inputStream.backward();
                break;
            }
            followEachOther &= inputStream.getRawIndex() == expectedIndex++;
            collected.add(peek);
        }
        return new GreedyTokens(collected, followEachOther);
    }

    /**
     * Fixed-arity budget collection. Pulls up to
     * {@link ArgumentType#getNumberOfParametersToConsume} tokens from the
     * stream. Negative or zero declared counts collect nothing.
     */
    private List<String> collectFixedTokens(Argument<S> argument, RawInputStream<S> inputStream) {
        int toConsume = argument.type().getNumberOfParametersToConsume(argument);
        if (toConsume <= 0) {
            return List.of();
        }
        List<String> collected = new ArrayList<>(toConsume);
        while (inputStream.hasNext() && collected.size() < toConsume) {
            collected.add(inputStream.next());
        }
        // Multi-token fixed-arity types ({@link SimpleArgumentType} with
        // {@code numberOfParameters > 1}) throw a raw IllegalArgumentException
        // on under-budget input ("expected N tokens but cursor has M").
        // That message is plumbing — surfacing it as a parse-derived error
        // would leak a stack-trace-grade phrase to the user instead of
        // letting the dispatcher's standard InvalidSyntax fallback fire
        // with the proper closest-usage hint. Treat under-budget here as
        // "this branch did not match" — empty token list short-circuits
        // {@code parseArgument} into the synthetic-failure path which
        // {@code execute} swallows by design.
        if (collected.size() < toConsume) {
            return List.of();
        }
        return collected;
    }

    /**
     * Tier-3 (complex / variable-arity) budget collection. Drains every
     * remaining token from the stream into the budget. The argument type's
     * {@link ArgumentType#parse} consumes an implementation-defined prefix
     * via the cursor; {@link #parseArgument} rolls the unused suffix back
     * to {@code inputStream} based on {@code cursor.position()} after parse.
     */
    private List<String> collectComplexTokens(RawInputStream<S> inputStream) {
        if (!inputStream.hasNext()) {
            return List.of();
        }
        List<String> collected = new ArrayList<>();
        while (inputStream.hasNext()) {
            collected.add(inputStream.next());
        }
        return collected;
    }

    /**
     * Attempts to bind {@code rawFlagInput} as one or more registered flags
     * for this node's pathway, consuming a value token from {@code inputStream}
     * if any of the matched flags is a value flag (not a switch).
     *
     * @param position the last node read before the flag
     * @return {@code true} if at least one registered flag was matched and
     *         bound into {@code flagSink}; {@code false} if the token does not
     *         match any registered flag (caller treats it as ordinary input).
     */
    private boolean tryExtractInlineFlag(
            String rawFlagInput,
            RawInputStream<S> inputStream,
            Node<S> position,
            Map<String, ParseResult<S>> flagSink
    ) throws CommandException {
        try {
            var extracted = extractFlagFromAnyPathway(rawFlagInput);
            if (extracted.isEmpty()) {
                return false;
            }
            String inline = Patterns.inlineFlagValue(rawFlagInput);
            List<String> valueTokens;
            int valueStart = inline != null ? -1 : inputStream.getRawIndex() + 1;
            if (inline != null) {
                valueTokens = List.of(inline);
            } else {
                valueTokens = FlagValueDrain.drain(inputStream, extracted, position, this::isRegisteredFlag);
            }
            for (var extractedFlag : extracted) {
                String key = extractedFlag.getName();
                if (flagSink.containsKey(key)) {
                    throw new studio.mevera.imperat.exception.DuplicateFlagException(key);
                }
                flagSink.put(
                        key,
                        this.parseFlagArgument(extractedFlag, rawFlagInput, valueTokens, valueStart, inputStream)
                );
            }
            return true;
        } catch (studio.mevera.imperat.exception.DuplicateFlagException dup) {
            // Surface as a hard error — the framework's
            // CommandExceptionHandler<DuplicateFlagException> chain will
            // present a proper "flag supplied more than once" message.
            throw dup;
        } catch (CommandException ignored) {
            return false;
        }
    }

    /**
     * Tries the node's {@link #originalPathway}'s {@link FlagExtractor}
     * first, then falls back to each pathway in {@link #terminalPathways}.
     *
     * <p>The fallback exists because {@code parseSubTree} attaches a
     * subcommand's tree-root to the parent tree without re-keying the
     * {@code originalPathway} — that root carries the subcommand's
     * empty default-pathway, while its TERMINAL pathway holds the real
     * flag definitions. Without this lookup walk, {@code --primary}
     * lookups against an empty {@link #originalPathway} extractor would
     * silently fail even though the flag IS reachable from this node's
     * terminal pathway.</p>
     *
     * <p><b>TODO (deferred):</b> the multi-extractor situation is a
     * symptom — the deeper fix is to make subcommand attachment unify
     * the FlagExtractor instance across the synthetic default pathway
     * and the @Execute-derived terminal pathway, so a Node has exactly
     * one authoritative extractor. Two viable approaches:
     * <ul>
     *   <li>{@code parseSubTree} re-keys the grafted root's
     *       {@code originalPathway} to the subcommand's terminal pathway.</li>
     *   <li>Synthetic default pathways share a FlagExtractor by reference
     *       with their terminal siblings via a shared registry.</li>
     * </ul>
     * Both touch {@link SuperCommandTree} / {@code Command} construction.
     * Edge case to mind when fixing: nodes with multiple terminal
     * pathways defining the SAME flag name with different value types —
     * the current first-match-wins fallback returns whichever pathway
     * was registered first. Document as "don't shadow flag names across
     * pathway scopes" until the unification lands.</p>
     */
    private java.util.Set<FlagArgument<S>> extractFlagFromAnyPathway(String rawFlagInput) throws CommandException {
        try {
            var primary = flags.extract(rawFlagInput);
            if (!primary.isEmpty()) {
                return primary;
            }
        } catch (CommandException ignored) {
            // Try terminal pathways before propagating.
        }
        CommandException lastFailure = null;
        for (CommandPathway<S> pathway : terminalPathways) {
            FlagExtractor<S> extractor = pathway.getFlagExtractor();
            if (extractor == flags) {
                continue;
            }
            try {
                var found = extractor.extract(rawFlagInput);
                if (!found.isEmpty()) {
                    return found;
                }
            } catch (CommandException ex) {
                lastFailure = ex;
            }
        }
        if (lastFailure != null) {
            throw lastFailure;
        }
        return java.util.Collections.emptySet();
    }

    private boolean isRegisteredFlag(String token) {
        if (!Patterns.isInputFlag(token)) {
            return false;
        }
        try {
            return !extractFlagFromAnyPathway(token).isEmpty();
        } catch (CommandException notAFlagHere) {
            return false;
        }
    }

    /** Whether {@code token} is a flag anywhere in the command, also of another overload or subcommand. */
    boolean isFlagOfCommand(String token) {
        if (!Patterns.isInputFlag(token)) {
            return false;
        }
        Node<S> root = this;
        while (root.parent != null) {
            root = root.parent;
        }
        return root.knowsFlag(token);
    }

    /** Whether {@code token} is a flag of this node or of anything below it. */
    boolean knowsFlag(String token) {
        return isRegisteredFlagHereOrBelow(token, true);
    }

    private boolean isRegisteredFlagHereOrBelow(String token, boolean inSubcommands) {
        if (isRegisteredFlag(token)) {
            return true;
        }
        for (Node<S> child : children) {
            if ((inSubcommands || !child.main.isCommand()) && child.isRegisteredFlagHereOrBelow(token, inSubcommands)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Fails if one of {@code tokens} is a flag of any overload of this command. This node may not know
     * the flag, but another way to read the line may, and must not lose to one that takes it for a value.
     */
    private void rejectFlagsOfOverloads(
            Argument<S> argument, List<String> tokens, FlagValueSpans<S> spans
    ) throws CommandException {
        Node<S> command = this;
        while (command.parent != null && !command.main.isCommand()) {
            command = command.parent;
        }
        for (String token : tokens) {
            if (spans.isFlagOfCommand(token, this) && command.isRegisteredFlagHereOrBelow(token, false)) {
                throw new CommandException("The flag '" + token + "' is no value for '" + argument.getName() + "'");
            }
        }
    }

    /** Whether {@code token} names a subcommand that can still follow this node, directly or after other arguments. */
    boolean leadsToSubcommand(String token) {
        for (Node<S> child : children) {
            if (child.main.isCommand() && child.main.asCommand().hasName(token) || child.leadsToSubcommand(token)) {
                return true;
            }
        }
        return false;
    }

    public Argument<S> getMainArgument() {
        return main;
    }

    public Argument<S> getData() {
        return main;
    }

    public @NotNull Collection<? extends Argument<S>> getOptionalArguments() {
        return optionals;
    }

    public String format() {
        return main.format();
    }

    public boolean isGreedy() {
        return isGreedyArgument(getMainArgument());
    }

    private boolean isGreedyArgument(Argument<S> argument) {
        return argument.isGreedy() || argument.type().isGreedy(argument);
    }

    /**
     * Tier-3 detector: an {@link ArgumentType} that is neither
     * {@link SimpleArgumentType} nor greedy — a custom variable-arity type
     * whose token consumption is decided at parse time by the cursor's
     * post-parse position. {@link #parseArgument} drains all remaining
     * stream tokens into the budget for these.
     */
    private boolean isComplexArgument(Argument<S> argument) {
        return !(argument.type().unmapped() instanceof studio.mevera.imperat.command.arguments.type.SimpleArgumentType<?, ?>);
    }

    /**
     * Returns the next non-flag main argument reachable by descending into the
     * first child of each subsequent node, or {@code null} if no such argument
     * exists. Used by greedy-collection logic to decide reservation and type
     * discrimination for downstream required arguments.
     */
    @Nullable
    private Argument<S> nextDiscriminatingArgument() {
        Node<S> n = this;
        while (!n.children.isEmpty()) {
            Node<S> first = n.children.iterator().next();
            Argument<S> arg = first.main;
            if (arg.isFlag()) {
                n = first;
                continue;
            }
            return arg;
        }
        return null;
    }

    /**
     * Counts the raw tokens that need to be reserved for downstream required
     * arguments — one token per node depth on the canonical descent path.
     * Optional arguments and flags don't reserve.
     */
    private int countReservedRawsForDownstream() {
        int reserve = 0;
        Node<S> n = this;
        while (!n.children.isEmpty()) {
            Node<S> first = n.children.iterator().next();
            if (!first.main.isFlag()) {
                reserve++;
            }
            n = first;
        }
        return reserve;
    }

    /**
     * Whether {@code argument}'s type is concrete enough to recognise its own
     * inputs (i.e. not a {@link String}-shaped greedy fallback, nor a type that
     * is {@linkplain ArgumentType#map mapped} from a String). When this is
     * true the greedy collector uses {@link #matchesParameterType} to yield
     * tokens to {@code argument} as soon as they parse cleanly.
     */
    private boolean canDiscriminate(@Nullable Argument<S> argument) {
        if (argument == null || argument.isGreedyString()) {
            return false;
        }
        return !TypeWrap.of(String.class).isSupertypeOf(argument.type().unmapped().type());
    }

    /**
     * Pure type-match probe: returns {@code true} iff {@code argument}'s
     * argument type accepts {@code input} without error. Used purely for
     * yield decisions; the actual binding happens later via the canonical
     * tree walk.
     */
    private boolean matchesParameterType(CommandContext<S> context, @Nullable Argument<S> argument, String input) {
        if (argument == null) {
            return false;
        }
        try {
            argument.type().parse(context, argument, Cursor.single(context, input));
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public PriorityList<Node<S>> getChildren() {
        return children;
    }

    @Override
    public @NotNull Priority getPriority() {
        return main.type().getPriority();
    }
}
