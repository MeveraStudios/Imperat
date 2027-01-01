package studio.mevera.imperat.command.suggestions;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * One completion of an argument, with an optional text that explains it.
 *
 * <p>Only the value counts for what the user has typed: completions are filtered and compared by it. Where a platform has
 * no place for the tooltip, such as a console, the value is shown alone.</p>
 *
 * @param value   the text that completes the command
 * @param tooltip what to show beside the value, or {@code null} for nothing. An empty text counts as nothing.
 * @since 4.5.0
 */
public record Suggestion(@NotNull String value, @Nullable String tooltip) {

    public Suggestion {
        Objects.requireNonNull(value, "value");
        if (tooltip != null && tooltip.isEmpty()) {
            tooltip = null;
        }
    }

    public static @NotNull Suggestion of(@NotNull String value) {
        return new Suggestion(value, null);
    }

    public static @NotNull Suggestion of(@NotNull String value, @Nullable String tooltip) {
        return new Suggestion(value, tooltip);
    }

    /** @return a new list with a suggestion without tooltip for each value, leaving out those that are {@code null} */
    public static @NotNull List<Suggestion> fromValues(@Nullable List<String> values) {
        List<Suggestion> suggestions = new ArrayList<>(values == null ? 0 : values.size());
        if (values != null) {
            for (String value : values) {
                if (value != null) {
                    suggestions.add(of(value));
                }
            }
        }
        return suggestions;
    }

    /** @return a new list with only the values, leaving out suggestions that are {@code null} */
    public static @NotNull List<String> toValues(@Nullable List<Suggestion> suggestions) {
        List<String> values = new ArrayList<>(suggestions == null ? 0 : suggestions.size());
        if (suggestions != null) {
            for (Suggestion suggestion : suggestions) {
                if (suggestion != null) {
                    values.add(suggestion.value());
                }
            }
        }
        return values;
    }

    public boolean hasTooltip() {
        return tooltip != null;
    }

    /** @return a suggestion of another value with the tooltip of this one */
    public @NotNull Suggestion withValue(@NotNull String value) {
        return new Suggestion(value, tooltip);
    }
}
