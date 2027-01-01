package studio.mevera.imperat.benchmarks;

import studio.mevera.imperat.context.ExecutionResult;

import java.util.List;
import java.util.Objects;

/**
 * Checks used by the setup of every benchmark: a line that fails, runs the wrong handler or completes to something
 * else has to stop the benchmark instead of being measured.
 */
final class Verification {

    private Verification() {
    }

    static void requireEqual(String what, Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new IllegalStateException(what + ": expected " + expected + " but got " + actual);
        }
    }

    /**
     * Compares without regard to the order, which Imperat does not promise.
     */
    static void requireSameEntries(String what, List<String> expected, List<String> actual) {
        requireEqual(what, expected.stream().sorted().toList(), actual.stream().sorted().toList());
    }

    static void requireSuccess(String line, ExecutionResult<BenchmarkSource> result) {
        if (result.hasFailed()) {
            throw new IllegalStateException("'" + line + "' failed", result.getError());
        }
    }
}
