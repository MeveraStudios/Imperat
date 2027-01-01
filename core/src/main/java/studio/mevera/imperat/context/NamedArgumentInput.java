package studio.mevera.imperat.context;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The input of a command whose platform hands over every value under the name of its argument, such as
 * the options of a Discord slash command. The command tree binds these values by name, so a value never
 * moves to another argument when an optional one is left out, and its text is never read as command syntax.
 *
 * <p>As a list it holds the same input the way it would be typed. That is what processors, events and
 * error messages see. {@link #getOriginalRaw()} joins those entries with spaces and without quotes, so the
 * end of a value cannot be told from it; read the values from this input instead. A processor may still
 * rewrite the list; the command then runs with the rewritten line, like any typed command.</p>
 *
 * @since 4.5.0
 */
@ApiStatus.Experimental
public final class NamedArgumentInput extends ArgumentInputImpl {

    private final List<String> path;
    private final Map<String, String> values;
    private final List<String> typedLine;
    private final @Nullable String argumentToComplete;

    private NamedArgumentInput(
            List<String> path,
            Map<String, String> values,
            List<String> typedLine,
            @Nullable String argumentToComplete,
            Collection<String> tokens
    ) {
        super(String.join(" ", typedLine), tokens);
        this.path = path;
        this.values = values;
        this.typedLine = typedLine;
        this.argumentToComplete = argumentToComplete;
    }

    /**
     * @param path      the names of the subcommands to run, outermost first, without the root command
     * @param values    the unchanged text of every supplied value by the name of its argument or flag, ignoring
     *                  case; a switch is on when its value is {@code true}
     * @param typedLine the tokens of the same input as a typed line, without the root command
     * @return the input to create a {@link CommandContext} with
     */
    public static @NotNull NamedArgumentInput of(
            @NotNull List<String> path,
            @NotNull Map<String, String> values,
            @NotNull List<String> typedLine
    ) {
        return create(path, values, typedLine, null);
    }

    /**
     * The input of a source that is still filling in one of the values. Complete it with a
     * {@link SuggestionContext}, whose {@linkplain SuggestionContext#getArgToComplete() argument to complete} is
     * the last entry of this input: the text so far.
     *
     * <p>A {@link studio.mevera.imperat.providers.SuggestionProvider} finds the values that are typed before that
     * one where a typed line has them: in {@code ban <user> <reason>}, entry 0 is the user when the reason is
     * completed, or an empty text if the user is not chosen yet. Flags come right before the text to complete. What
     * is typed behind it in a line is not among the entries, but {@link #value} knows that too.</p>
     *
     * <p>An argument that a subcommand inherits without being attached to it has no fixed place in a line. It is only
     * among the entries if it is filled in, so look it up with {@link #value}.</p>
     *
     * @param path               the names of the subcommands, outermost first, without the root command
     * @param values             the unchanged text of every value so far, including the one to complete, like for {@link #of}
     * @param argumentToComplete the name of the argument or flag whose value is to be completed
     * @return the input to create a {@link SuggestionContext} with
     * @throws IllegalArgumentException if there is no value for the argument to complete; it can be empty
     */
    public static @NotNull NamedArgumentInput toComplete(
            @NotNull List<String> path,
            @NotNull Map<String, String> values,
            @NotNull String argumentToComplete
    ) {
        return create(path, values, path, argumentToComplete).typedAfter(path);
    }

    /**
     * @param typedBefore the tokens of the line that the text to complete follows
     * @return the same input to complete, as the end of that line
     */
    @ApiStatus.Internal
    public @NotNull NamedArgumentInput typedAfter(@NotNull List<String> typedBefore) {
        String text = argumentToComplete == null ? null : value(argumentToComplete);
        if (text == null) {
            throw new IllegalArgumentException("There is no value to complete for '" + argumentToComplete + "'");
        }
        List<String> line = new ArrayList<>(typedBefore);
        line.add(text);
        return create(path, values, line, argumentToComplete);
    }

    private static NamedArgumentInput create(
            List<String> path,
            Map<String, String> values,
            List<String> typedLine,
            @Nullable String argumentToComplete
    ) {
        Map<String, String> byName = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        byName.putAll(values);
        List<String> line = List.copyOf(typedLine);
        return new NamedArgumentInput(
                List.copyOf(path), Collections.unmodifiableMap(byName), line, argumentToComplete, line);
    }

    /** @return the names of the subcommands to run, outermost first, without the root command */
    public @NotNull List<String> path() {
        return path;
    }

    /** @return the supplied values by argument or flag name; lookups ignore case */
    public @NotNull Map<String, String> values() {
        return values;
    }

    /**
     * @param argumentName the name of an argument or flag, in any case
     * @return the unchanged text supplied for it, or {@code null} when it was left out
     */
    public @Nullable String value(@NotNull String argumentName) {
        return values.get(argumentName);
    }

    /**
     * @return the name of the argument or flag whose value the source is still filling in, or {@code null} if this
     * is the input of a command to run
     */
    public @Nullable String argumentToComplete() {
        return argumentToComplete;
    }

    /** @return whether the typed line was changed after this input was created, so the named values are outdated */
    public boolean isRewritten() {
        return !typedLine.equals(this);
    }

    @Override
    public @NotNull ArgumentInput copy() {
        return new NamedArgumentInput(path, values, typedLine, argumentToComplete, this);
    }
}
