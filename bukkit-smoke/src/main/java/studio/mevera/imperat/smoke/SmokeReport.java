package studio.mevera.imperat.smoke;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.smoke.KnownFailures.KnownFailure;

import java.util.List;
import java.util.function.Consumer;

/** Prints one line for each check, in the format the 'Paper Smoke Test' workflow reads. */
final class SmokeReport {

    private static final String PREFIX = "[IMPERAT-SMOKE] ";

    private final Consumer<String> output;
    private final List<KnownFailure> knownFailures;
    private int passed;
    private int failed;

    SmokeReport(@NotNull Consumer<String> output, @NotNull List<KnownFailure> knownFailures) {
        this.output = output;
        this.knownFailures = knownFailures;
    }

    void info(@NotNull String line) {
        output.accept(PREFIX + line);
    }

    void check(@NotNull String name, @NotNull Check check) {
        try {
            check.run();
        } catch (CheckFailure e) {
            fail(name, e.getMessage());
            return;
        } catch (Exception | LinkageError | StackOverflowError e) {
            fail(name, e.toString());
            return;
        }
        passed++;
        info("PASS " + name);
    }

    private void fail(String name, String reason) {
        String firstLine = reason.lines().findFirst().orElse("");
        for (KnownFailure known : knownFailures) {
            if (known.covers(name)) {
                info("KNOWN " + name + ": " + known.reason() + " (" + firstLine + ")");
                return;
            }
        }
        failed++;
        info("FAIL " + name + ": " + firstLine);
    }

    void finish() {
        info("RESULT passed=" + passed + " failed=" + failed);
    }

    interface Check {

        void run() throws Exception;
    }

    static final class CheckFailure extends RuntimeException {

        CheckFailure(@NotNull String reason) {
            super(reason);
        }
    }
}
