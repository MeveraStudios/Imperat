package studio.mevera.imperat.smoke;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.BukkitCommandSource;

/** What the test commands answer: the sender reads it, and the self test compares it. */
final class Answers {

    private @Nullable String last;
    private @Nullable BukkitCommandSource lastSource;

    void answer(@NotNull BukkitCommandSource source, @NotNull String answer) {
        last = answer;
        lastSource = source;
        source.reply(answer);
    }

    void clear() {
        last = null;
        lastSource = null;
    }

    /** The answer since the last {@link #clear()}, or {@code null} when no command was executed. */
    @Nullable String last() {
        return last;
    }

    @Nullable BukkitCommandSource lastSource() {
        return lastSource;
    }
}
