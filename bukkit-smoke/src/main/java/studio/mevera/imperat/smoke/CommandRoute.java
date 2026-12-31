package studio.mevera.imperat.smoke;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** A way for a command line of the console to reach Imperat. */
interface CommandRoute {

    @NotNull String name();

    @NotNull Outcome run(@NotNull String line);

    @NotNull List<String> suggest(@NotNull String line);

    /**
     * @param answer    what the command answered, or {@code null} when it was not executed
     * @param rejection why the server did not accept the line, or {@code null} when it did
     */
    record Outcome(@Nullable String answer, @Nullable String rejection) {
    }
}
