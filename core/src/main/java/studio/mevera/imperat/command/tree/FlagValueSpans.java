package studio.mevera.imperat.command.tree;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.FlagData;
import studio.mevera.imperat.util.Patterns;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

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
 * of the line, including its required arguments. A value never reaches into the next flag, and an
 * inline value ({@code -name=value}) is always the one token.</p>
 *
 * @since 4.5.0
 */
@ApiStatus.Internal
public final class FlagValueSpans<S extends CommandSource> {

    /** Bounds the work spent on a long line that matches in no way. */
    private static final int MAX_WALKS = 128;

    /** How many tokens past the typed ones are tried to see whether an undeclared count can grow. */
    private static final int GROWTH_LOOKAHEAD = 2;

    private final Map<Site<S>, NavigableSet<Integer>> countsPerSite = new HashMap<>();
    /** The counts to try per flag, keyed by the position of the flag in the line. */
    private final TreeMap<Integer, NavigableSet<Integer>> choices = new TreeMap<>();
    private final Map<Integer, Integer> limits = new HashMap<>();
    private boolean hasAlternatives;
    private boolean tryingAlternatives;
    private int walks;

    /** Whether the walk met a flag whose value may span another number of tokens than declared. */
    public boolean hasAlternatives() {
        return hasAlternatives;
    }

    /** Lets the flags of the following walks take the largest count they can parse. */
    public void tryAlternatives() {
        tryingAlternatives = true;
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
     */
    public int tokenCount(
            @NotNull RawInputStream<S> stream,
            @NotNull Collection<FlagArgument<S>> flags,
            @NotNull Predicate<String> isRegisteredFlag
    ) {
        int declared = FlagValueDrain.requiredTokenCount(flags);
        CommandContext<S> context = stream.getContext();
        if (!spansVary(context, flags) || Patterns.inlineFlagValue(stream.current()) != null) {
            return declared;
        }
        hasAlternatives = true;
        if (!tryingAlternatives) {
            return declared;
        }

        int flagIndex = stream.getRawIndex();
        List<String> available = tokensBeforeNextFlag(stream, isRegisteredFlag);
        NavigableSet<Integer> counts = countsPerSite.computeIfAbsent(
                new Site<>(flagIndex, flags.stream().map(FlagArgument::flagData).toList(), available.size()),
                site -> parsableCounts(context, flags, available)
        );
        if (counts.isEmpty()) {
            return declared;
        }
        choices.computeIfAbsent(flagIndex, index -> new TreeSet<>()).addAll(counts);
        Integer count = counts.floor(limits.getOrDefault(flagIndex, Integer.MAX_VALUE));
        return count == null ? declared : count;
    }

    /** Whether the value of {@code flag} can be complete within the {@code typed} tokens. */
    public static <S extends CommandSource> boolean canEnd(
            @NotNull CommandContext<S> context, @NotNull FlagArgument<S> flag, @NotNull List<String> typed
    ) {
        List<FlagArgument<S>> flags = List.of(flag);
        return spansVary(context, flags)
                       ? !parsableCounts(context, flags, typed).isEmpty()
                       : typed.size() >= FlagValueDrain.requiredTokenCount(flags);
    }

    /** Whether the token that follows the {@code typed} ones can still belong to the value of {@code flag}. */
    public static <S extends CommandSource> boolean canContinue(
            @NotNull CommandContext<S> context, @NotNull FlagArgument<S> flag, @NotNull List<String> typed
    ) {
        List<FlagArgument<S>> flags = List.of(flag);
        if (typed.size() < FlagValueDrain.requiredTokenCount(flags)) {
            return true;
        }
        if (!spansVary(context, flags)) {
            return false;
        }
        ArgumentType<S, ?> type = flag.flagData().inputType();
        if (type.isGreedy(flag)) {
            return true;
        }

        // The next token is unknown, so the last typed one stands in for it: "1" can grow into
        // the position "1 1", while "home" cannot grow into "home home".
        boolean undeclared = type.hasVariableTokenCount(flag, context.imperatConfig());
        int longest = undeclared
                              ? typed.size() + GROWTH_LOOKAHEAD
                              : type.getTokenCounts(flag, context.imperatConfig()).last();
        List<String> sample = new ArrayList<>(typed);
        while (sample.size() < longest) {
            sample.add(typed.getLast());
            if (parse(context, flag, sample).used() > typed.size()) {
                return true;
            }
        }
        if (canEnd(context, flag, typed)) {
            return false;
        }
        // Not a value yet: it lacks tokens, unless the type gave up on one of the typed ones.
        return undeclared ? parse(context, flag, sample).readPast(typed.size()) : longest > typed.size();
    }

    private static <S extends CommandSource> boolean spansVary(CommandContext<S> context, Collection<FlagArgument<S>> flags) {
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
    private static <S extends CommandSource> NavigableSet<Integer> parsableCounts(
            CommandContext<S> context, Collection<FlagArgument<S>> flags, List<String> tokens
    ) {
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
        int count = undeclared ? tokens.size() : Math.min(tokens.size(), declared.last());
        while (count > 0) {
            int used = tokensUsed(context, flags, tokens.subList(0, count));
            if (used == count && (undeclared || declared.contains(count))) {
                parsable.add(count);
            }
            // A value that ends earlier reads the same with every count in between.
            count = used > 0 && used < count ? used : count - 1;
        }
        return parsable;
    }

    /** How many of {@code tokens} the flags read as their value, 0 if one of them rejects it. */
    private static <S extends CommandSource> int tokensUsed(
            CommandContext<S> context, Collection<FlagArgument<S>> flags, List<String> tokens
    ) {
        int used = 0;
        for (FlagArgument<S> flag : flags) {
            if (flag.isSwitch()) {
                continue;
            }
            int usedByFlag = parse(context, flag, tokens).used();
            if (usedByFlag == 0) {
                return 0;
            }
            used = Math.max(used, usedByFlag);
        }
        return used;
    }

    private static <S extends CommandSource> Attempt parse(CommandContext<S> context, FlagArgument<S> flag, List<String> tokens) {
        Cursor<S> cursor = FlagValueDrain.cursor(context, tokens);
        try {
            flag.flagData().inputType().parse(context, flag, cursor);
            return new Attempt(true, cursor.position());
        } catch (Throwable rejected) {
            return new Attempt(false, cursor.position());
        }
    }

    private static <S extends CommandSource> List<String> tokensBeforeNextFlag(
            RawInputStream<S> stream, Predicate<String> isRegisteredFlag
    ) {
        RawInputStream<S> lookahead = stream.copy();
        List<String> tokens = new ArrayList<>();
        while (lookahead.hasNext()) {
            String token = lookahead.next();
            if (isRegisteredFlag.test(token)) {
                break;
            }
            tokens.add(token);
        }
        return tokens;
    }

    /** One place in the line where one scope sees flags; other scopes may read the same token differently. */
    private record Site<S extends CommandSource>(int flagIndex, List<FlagData<S>> flags, int availableTokens) {

    }

    private record Attempt(boolean accepted, int position) {

        int used() {
            return accepted ? position : 0;
        }

        /** Types that work on a snapshot leave the cursor at 0, which says nothing about how far they read. */
        boolean readPast(int tokens) {
            return position == 0 || position > tokens;
        }
    }
}
