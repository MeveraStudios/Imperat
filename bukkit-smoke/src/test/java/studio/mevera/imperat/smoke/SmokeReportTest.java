package studio.mevera.imperat.smoke;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import studio.mevera.imperat.smoke.KnownFailures.KnownFailure;
import studio.mevera.imperat.smoke.SmokeReport.CheckFailure;

import java.util.ArrayList;
import java.util.List;

/** The workflow decides by these lines whether the run failed. */
class SmokeReportTest {

    private static final List<KnownFailure> KNOWN = List.of(new KnownFailure("late-.*", "fixed in #1"));

    private final List<String> lines = new ArrayList<>();

    @Test
    void countsPassedAndFailedChecks() {
        SmokeReport report = report();
        report.check("good", () -> {
        });
        report.check("bad", () -> {
            throw new CheckFailure("wrong answer");
        });
        report.check("broken", () -> {
            throw new NoClassDefFoundError("missing/Type");
        });
        report.finish();

        assertEquals(List.of(
                "[IMPERAT-SMOKE] PASS good",
                "[IMPERAT-SMOKE] FAIL bad: wrong answer",
                "[IMPERAT-SMOKE] FAIL broken: java.lang.NoClassDefFoundError: missing/Type",
                "[IMPERAT-SMOKE] RESULT passed=1 failed=2"
        ), lines);
    }

    @Test
    void doesNotCountAKnownFailure() {
        SmokeReport report = report();
        report.check("late-registration", () -> {
            throw new CheckFailure("rejected\nsecond line");
        });
        report.finish();

        assertEquals(List.of(
                "[IMPERAT-SMOKE] KNOWN late-registration: fixed in #1 (rejected)",
                "[IMPERAT-SMOKE] RESULT passed=0 failed=0"
        ), lines);
    }

    @Test
    void countsAKnownFailureThatPasses() {
        SmokeReport report = report();
        report.check("late-registration", () -> {
        });
        report.finish();

        assertEquals(List.of(
                "[IMPERAT-SMOKE] PASS late-registration",
                "[IMPERAT-SMOKE] RESULT passed=1 failed=0"
        ), lines);
    }

    @Test
    void failsACheckThatOnlyContainsTheNameOfAKnownFailure() {
        report().check("too-late-registration", () -> {
            throw new CheckFailure("rejected");
        });

        assertEquals(List.of("[IMPERAT-SMOKE] FAIL too-late-registration: rejected"), lines);
    }

    private SmokeReport report() {
        return new SmokeReport(lines::add, KNOWN);
    }
}
