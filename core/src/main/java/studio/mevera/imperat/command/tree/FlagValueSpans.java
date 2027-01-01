package studio.mevera.imperat.command.tree;

import studio.mevera.imperat.context.QuoteStyle;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.FlagData;
import studio.mevera.imperat.context.internal.ParseAttempt;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.util.Patterns;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Decides how many tokens the value of each flag takes while one line is matched.
 *
 * <p>Some types read a varying number of tokens: an {@code Either<Coord, String>} takes two for
 * {@code 1 2} but one for {@code home}. Which count is right depends on the rest of the line, so
 * a line with such a flag may be walked more than once:</p>
 * <ol>
 *   <li>The first walk gives every flag the count its type declares in
 *       {@link ArgumentType#getNumberOfParametersToConsume}. If the whole line matches, that
 *       reading is final.</li>
 *   <li>Otherwise every flag takes the largest count its type can parse, and each
 *       {@link #next()} makes the last flag that still can take fewer tokens, until the whole
 *       line matches.</li>
 * </ol>
 *
 * <p>So, from left to right, each flag takes the most tokens that still leave a match for the rest
 * of the line, including its required arguments. The repeated walks also keep these limits:</p>
 * <ul>
 *   <li>A line stays with its subcommand: {@code arena delete -tags a b home} deletes {@code home}
 *       and never runs {@code arena} with the argument {@code delete}, if {@code delete} knows one of
 *       the flags after it or the first walk ended in it. If no count completes the subcommand, the
 *       line stays rejected.</li>
 *   <li>A value ends before the next flag, also if only another overload or a subcommand knows it.</li>
 *   <li>From its second token on, a value ends before the name of a subcommand that can still
 *       follow, so {@code -tags a b list} runs {@code list}.</li>
 *   <li>An overload matches only if it declares every flag that was typed for it.</li>
 *   <li>An inline value ({@code -name=value}) is always the one token.</li>
 * </ul>
 *
 * <p>The repeated walks parse each argument at most once more for the same tokens, however many
 * walks there are.</p>
 *
 * @since 4.5.0
 */
@ApiStatus.Internal
public final class FlagValueSpans<S extends CommandSource> {

    /** Bounds the work spent on a long line that matches in no way. */
    private static final int MAX_WALKS = 128;

    /** How many tokens past the typed ones are tried to see whether an undeclared count can grow. */
    private static final int GROWTH_LOOKAHEAD = 2;

    private final CommandContext<S> context;
    private final Map<Site<S>, NavigableSet<Integer>> countsPerSite = new HashMap<>();
    /** What each argument made of the tokens it was given, so that repeated walks do not parse them again. */
    private final Map<Argument<S>, Map<Input, Parsed>> parsed = new IdentityHashMap<>();
    private final Map<String, Boolean> flagsOfCommand = new HashMap<>();
    /** The counts to try per flag, keyed by the position of the flag in the line. */
    private final TreeMap<Integer, NavigableSet<Integer>> choices = new TreeMap<>();
    private final Map<Integer, Integer> limits = new HashMap<>();
    private boolean hasAlternatives;
    private boolean tryingAlternatives;
    private int walks;

    FlagValueSpans(@NotNull CommandContext<S> context) {
        this.context = context;
    }

    /** Whether the walk met a flag whose value may span another number of tokens than declared. */
    public boolean hasAlternatives() {
        return hasAlternatives;
    }

    /**
     * Fails if the token at {@code index} names a subcommand that can stand there and knows one of the
     * following flags. In a repeated walk no argument may take such a token: the line is meant for the
     * subcommand, and must not run the command above it just because a longer value makes it match.
     *
     * @param node     the node that reads the token
     * @param argument the main argument of {@code node} or one of its optional arguments
     */
    public void rejectSubcommandName(
            @NotNull RawInputStream<S> line, int index, @NotNull Node<S> node, @NotNull Argument<S> argument
    ) throws CommandException {
        Node<S> position = argument == node.getMainArgument() ? node.parent : node;
        if (!tryingAlternatives || argument.isCommand() || position == null) {
            return;
        }
        RawInputStream<S> rest = line.copyAndSetAtIndex(index);
        String token = rest.current();
        for (Node<S> child : position.children) {
            if (child.getMainArgument().isCommand() && child.getMainArgument().asCommand().hasName(token) && knowsFlagIn(rest, child)) {
                throw new CommandException("The subcommand '" + token + "' is no value for '" + argument.getName() + "'");
            }
        }
    }

    private boolean knowsFlagIn(RawInputStream<S> rest, Node<S> subcommand) {
        RawInputStream<S> tokens = rest.copy();
        while (tokens.hasNext()) {
            if (subcommand.knowsFlag(tokens.next())) {
                return true;
            }
        }
        return false;
    }

    /** How many tokens of {@code line} name a subcommand below {@code root}; no walk can match more of them. */
    public int countSubcommandNames(@NotNull RawInputStream<S> line, @NotNull Node<S> root) {
        int names = 0;
        RawInputStream<S> tokens = line.copyAndSetAtIndex(-1);
        while (tokens.hasNext()) {
            if (root.leadsToSubcommand(tokens.next())) {
                names++;
            }
        }
        return names;
    }

    /** Lets the flags of the following walks take the largest count they can parse. */
    public void tryAlternatives() {
        tryingAlternatives = true;
    }

    /** Whether the current walk repeats an earlier one with other token counts. */
    boolean isTryingAlternatives() {
        return tryingAlternatives;
    }

    /** Whether {@code token} is a flag anywhere in the command of {@code node}. */
    boolean isFlagOfCommand(String token, Node<S> node) {
        return flagsOfCommand.computeIfAbsent(token, node::isFlagOfCommand);
    }

    /**
     * Moves on to the next combination of token counts.
     *
     * @return {@code false} once every combination was tried
     */
    public boolean next() {
        if (++walks >= MAX_WALKS) {
            return false;
        }
        while (!choices.isEmpty()) {
            int flagIndex = choices.lastKey();
            NavigableSet<Integer> counts = choices.get(flagIndex);
            Integer current = counts.floor(limits.getOrDefault(flagIndex, Integer.MAX_VALUE));
            Integer smaller = current == null ? null : counts.lower(current);
            if (smaller != null) {
                limits.put(flagIndex, smaller);
                return true;
            }
            choices.remove(flagIndex);
            limits.remove(flagIndex);
        }
        return false;
    }

    /**
     * The number of tokens {@code flags} take in the current walk. {@code stream} has just read
     * their token; its position does not change.
     *
     * @param position the last node read before the flags, which tells what can follow them
     */
    public int tokenCount(
            @NotNull RawInputStream<S> stream, @NotNull Collection<FlagArgument<S>> flags, @NotNull Node<S> position
    ) {
        int declared = FlagValueDrain.requiredTokenCount(flags);
        if (!spansVary(flags) || Patterns.inlineFlagValue(stream.current()) != null) {
            return declared;
        }
        hasAlternatives = true;
        if (!tryingAlternatives) {
            return declared;
        }

        int flagIndex = stream.getRawIndex();
        NavigableSet<Integer> counts = countsPerSite.computeIfAbsent(
                new Site<>(flagIndex, flags.stream().map(FlagArgument::flagData).toList(), position),
                site -> parsableCounts(flags, availableTokens(stream, position))
        );
        if (counts.isEmpty()) {
            return declared;
        }
        choices.computeIfAbsent(flagIndex, index -> new TreeSet<>()).addAll(counts);
        Integer count = counts.floor(limits.getOrDefault(flagIndex, Integer.MAX_VALUE));
        return count == null ? declared : count;
    }

    /**
     * Lets {@code argument} read its value off the start of {@code cursor}. Once alternatives are
     * tried, an argument that is given the same tokens again gets the same result without parsing.
     *
     * @return the value, together with the call of the type that returned it
     */
    public @NotNull Parsed parse(
            @NotNull ArgumentType<S, ?> type, @NotNull Argument<S> argument, @NotNull Cursor<S> cursor
    ) throws Throwable {
        Parsed result;
        if (tryingAlternatives) {
            result = parseOnce(type, argument, cursor.snapshot());
            cursor.commitFromPosition(result.position());
        } else {
            result = attemptParse(type, argument, cursor);
        }
        if (result.error() != null) {
            throw result.error();
        }
        return result;
    }

    /**
     * Where the token after the {@code typed} ones can belong, which follow the token of {@code flag}.
     *
     * @param position the node that read the flag, which tells what can follow it
     */
    public @NotNull NextToken nextToken(@NotNull FlagArgument<S> flag, @NotNull List<String> typed, @NotNull Node<S> position) {
        List<FlagArgument<S>> flags = List.of(flag);
        boolean incomplete = typed.size() < FlagValueDrain.requiredTokenCount(flags);
        if (!spansVary(flags)) {
            return incomplete ? NextToken.IN_VALUE : NextToken.AFTER_VALUE;
        }
        if (!incomplete && valueLimit(typed, position) < typed.size()) {
            return NextToken.AFTER_VALUE;
        }

        // The next token is unknown, so the last typed one stands in for it: "1" can grow into
        // the position "1 1", while "home" cannot grow into "home home".
        ArgumentType<S, ?> type = flag.flagData().inputType();
        int longest = type.hasVariableTokenCount(flag, context.imperatConfig())
                              ? typed.size() + GROWTH_LOOKAHEAD
                              : type.getTokenCounts(flag, context.imperatConfig()).last();
        List<String> sample = new ArrayList<>(typed);
        while (!incomplete && sample.size() < longest) {
            sample.add(typed.getLast());
            incomplete = parseOnce(type, flag, Cursor.of(context, sample)).tokensUsed() > typed.size();
        }

        boolean canEnd = !parsableCounts(flags, typed).isEmpty();
        if (incomplete) {
            return canEnd ? NextToken.IN_OR_AFTER_VALUE : NextToken.IN_VALUE;
        }
        // Without a value so far, a longer one may still come: "world" can start "world 1 2 3".
        return canEnd || longest <= typed.size() ? NextToken.AFTER_VALUE : NextToken.IN_OR_AFTER_VALUE;
    }

    private boolean spansVary(Collection<FlagArgument<S>> flags) {
        for (FlagArgument<S> flag : flags) {
            ArgumentType<S, ?> type = flag.flagData().inputType();
            if (type != null && (type.hasVariableTokenCount(flag, context.imperatConfig())
                                         || type.getTokenCounts(flag, context.imperatConfig()).size() > 1)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Every number of leading {@code tokens} that is exactly one value for {@code flags}. Combined
     * flags ({@code -ab}) share their tokens, so all of them have to accept these.
     */
    private NavigableSet<Integer> parsableCounts(Collection<FlagArgument<S>> flags, List<String> tokens) {
        boolean undeclared = false;
        NavigableSet<Integer> declared = new TreeSet<>();
        for (FlagArgument<S> flag : flags) {
            ArgumentType<S, ?> type = flag.flagData().inputType();
            if (type != null) {
                undeclared |= type.hasVariableTokenCount(flag, context.imperatConfig());
                declared.addAll(type.getTokenCounts(flag, context.imperatConfig()));
            }
        }

        NavigableSet<Integer> parsable = new TreeSet<>();
        // Even if a value ends earlier, the counts in between can be values: with a token too many, one alternative of
        // Either<List<Integer>, String> fails, and the other one reads a single token.
        for (int count = undeclared ? tokens.size() : Math.min(tokens.size(), declared.last()); count > 0; count--) {
            if ((undeclared || declared.contains(count))
                        && tokensUsed(flags, List.copyOf(tokens.subList(0, count))) == count) {
                parsable.add(count);
            }
        }
        return parsable;
    }

    /** How many of {@code tokens} the flags read as their value, 0 if one of them rejects it. */
    private int tokensUsed(Collection<FlagArgument<S>> flags, List<String> tokens) {
        int used = 0;
        for (FlagArgument<S> flag : flags) {
            if (flag.isSwitch()) {
                continue;
            }
            int usedByFlag = parseOnce(flag.flagData().inputType(), flag, Cursor.of(context, tokens)).tokensUsed();
            if (usedByFlag == 0) {
                return 0;
            }
            used = Math.max(used, usedByFlag);
        }
        return used;
    }

    /** @param cursor at its start; it only moves if these tokens were not parsed before */
    private Parsed parseOnce(ArgumentType<S, ?> type, Argument<S> argument, Cursor<S> cursor) {
        Map<Input, Parsed> results = parsed.computeIfAbsent(argument, key -> new HashMap<>());
        Input input = Input.of(cursor);
        Parsed result = results.get(input);
        if (result == null) {
            result = attemptParse(type, argument, cursor);
            results.put(input, result);
        }
        return result;
    }

    private Parsed attemptParse(ArgumentType<S, ?> type, Argument<S> argument, Cursor<S> cursor) {
        ParseAttempt attempt = new ParseAttempt(context);
        try (var ignored = ParseAttempt.enter(attempt)) {
            Object value = type.parse(context, argument, cursor);
            return new Parsed(value, null, cursor.position(), attempt);
        } catch (Throwable rejected) {
            return new Parsed(null, rejected, cursor.position(), attempt);
        }
    }

    /** The tokens after the current one of {@code stream} that a flag value may take. */
    private List<String> availableTokens(RawInputStream<S> stream, Node<S> position) {
        RawInputStream<S> lookahead = stream.copy();
        List<String> tokens = new ArrayList<>();
        while (lookahead.hasNext()) {
            tokens.add(lookahead.next());
        }
        return tokens.subList(0, valueLimit(tokens, position));
    }

    /** How many of {@code tokens} a flag value may take before something else starts. */
    private int valueLimit(List<String> tokens, Node<S> position) {
        for (int index = 0; index < tokens.size(); index++) {
            String token = tokens.get(index);
            if (isFlagOfCommand(token, position) || index > 0 && position.leadsToSubcommand(token)) {
                return index;
            }
        }
        return tokens.size();
    }

    /** Where the token under the cursor can belong, seen from the flag before it. */
    public enum NextToken {
        IN_VALUE,
        IN_OR_AFTER_VALUE,
        AFTER_VALUE
    }

    /** One place in the line where one scope sees flags; other scopes may read the same token differently. */
    private record Site<S extends CommandSource>(int flagIndex, List<FlagData<S>> flags, Node<S> position) {

    }

    /** What a type can read off a cursor. The same tokens may have been typed with other spaces and quotes. */
    private record Input(List<String> tokens, List<QuoteStyle> quotes, String textAsTyped) {

        static Input of(Cursor<?> cursor) {
            List<String> tokens = new ArrayList<>(cursor.size());
            List<QuoteStyle> quotes = new ArrayList<>(cursor.size());
            Cursor<?> walk = cursor.snapshot();
            while (walk.hasNext()) {
                quotes.add(walk.peekQuoteStyle());
                tokens.add(walk.next());
            }
            return new Input(tokens, quotes, cursor.textAsTyped(0, cursor.size()));
        }
    }

    /**
     * What a type made of some tokens.
     *
     * @param attempt the call that parsed them, which stays the same if the result is used again
     */
    public record Parsed(@Nullable Object value, @Nullable Throwable error, int position, @NotNull ParseAttempt attempt) {

        int tokensUsed() {
            return error == null ? position : 0;
        }
    }
}
