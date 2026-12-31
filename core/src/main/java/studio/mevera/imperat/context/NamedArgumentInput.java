package studio.mevera.imperat.context;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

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

    private NamedArgumentInput(
            List<String> path,
            Map<String, String> values,
            List<String> typedLine,
            Collection<String> tokens
    ) {
        super(String.join(" ", typedLine), tokens);
        this.path = path;
        this.values = values;
        this.typedLine = typedLine;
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
        Map<String, String> byName = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        byName.putAll(values);
        List<String> line = List.copyOf(typedLine);
        return new NamedArgumentInput(List.copyOf(path), Collections.unmodifiableMap(byName), line, line);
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

    /** @return whether the typed line was changed after this input was created, so the named values are outdated */
    public boolean isRewritten() {
        return !typedLine.equals(this);
    }

    @Override
    public @NotNull ArgumentInput copy() {
        return new NamedArgumentInput(path, values, typedLine, this);
    }
}
