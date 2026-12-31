package studio.mevera.imperat.gradle;

import me.champeau.gradle.japicmp.report.RichReportData;
import me.champeau.gradle.japicmp.report.RichReportRenderer;
import me.champeau.gradle.japicmp.report.Severity;
import me.champeau.gradle.japicmp.report.Violation;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;

/**
 * Writes the breaks found by {@link ApiBreakRule} as Markdown, and prints them when the check fails because of them.
 * The report title is the name of the module, as it is used in the list of accepted breaks.
 */
public final class ApiBreakReport implements RichReportRenderer {

    @Override
    public void render(File file, RichReportData data) {
        List<String> breaks = select(Severity.error, data);
        String report = render(data.getReportTitle(), data.getDescription(), breaks, select(Severity.accepted, data));
        try {
            Files.writeString(file.toPath(), report);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (!breaks.isEmpty()) {
            System.err.println(report);
        }
    }

    private static List<String> select(Severity severity, RichReportData data) {
        return data.getViolations().values().stream()
                       .flatMap(List::stream)
                       .filter(violation -> violation.getSeverity() == severity)
                       .map(Violation::getHumanExplanation)
                       .sorted()
                       .toList();
    }

    private static String render(String module, String description, List<String> breaks, List<String> acceptedBreaks) {
        StringBuilder report = new StringBuilder("### ").append(description).append("\n\n");
        if (breaks.isEmpty()) {
            report.append(acceptedBreaks.isEmpty() ? "No API breaks.\n" : "No API breaks apart from the accepted ones.\n");
        } else {
            report.append("API breaks: ").append(breaks.size()).append("\n\n```\n");
            breaks.forEach(apiBreak -> report.append(module).append(" | ").append(apiBreak).append(" | <reason>\n"));
            report.append("```\n\nKeep the old API working, for example with a deprecated overload or a default method. ")
                    .append("Only if the break is intended, copy its line to gradle/accepted-api-breaks.txt ")
                    .append("and replace <reason>.\n");
        }
        if (!acceptedBreaks.isEmpty()) {
            report.append("\nAccepted breaks: ").append(acceptedBreaks.size()).append("\n\n");
            acceptedBreaks.forEach(apiBreak -> report.append("- `").append(apiBreak).append("`\n"));
        }
        return report.toString();
    }
}
