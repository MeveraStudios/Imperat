package studio.mevera.imperat.smoke;

import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Checks that fail until a fix is merged. They print {@code KNOWN} instead of {@code FAIL} and do not fail the run.
 * Remove an entry together with the merge of its fix: from then on the check guards that fix.
 */
final class KnownFailures {

    static final List<KnownFailure> UNTIL_FIXED = List.of(
            new KnownFailure("argument-named-switch.*",
                    "an argument named 'switch' beside a switch and a value flag overflows the stack, fixed by pull request #61")
    );

    /**
     * @param checks matches the whole name of the check
     * @param reason what is broken, and where it is being fixed
     */
    record KnownFailure(@NotNull Pattern checks, @NotNull String reason) {

        KnownFailure(@NotNull String checks, @NotNull String reason) {
            this(Pattern.compile(checks), reason);
        }

        boolean covers(@NotNull String check) {
            return checks.matcher(check).matches();
        }
    }

    private KnownFailures() {
    }
}
