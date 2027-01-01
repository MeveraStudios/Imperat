package studio.mevera.imperat.processor;

import java.util.List;
import java.util.stream.IntStream;

/** Turns the members of a class into a source file whose class {@code Commands} can be registered. */
final class CommandSources {

    /** Marks the line that a message has to point to. */
    static final String MARKER = "//!";

    private static final String IMPORTS = """
            import java.util.*; \
            import java.util.concurrent.TimeUnit; \
            import studio.mevera.imperat.annotations.types.*; \
            import studio.mevera.imperat.annotations.types.Optional; \
            import studio.mevera.imperat.command.arguments.*; \
            import studio.mevera.imperat.context.*; \
            import studio.mevera.imperat.tests.TestCommandSource;
            """;

    private CommandSources() {
    }

    /** A class without annotations. */
    static String plain(String members) {
        return IMPORTS + "public class Commands {\n" + members + "\n}\n";
    }

    /** The class of the root command {@code r}. */
    static String root(String members) {
        return IMPORTS + "@RootCommand(\"r\") public class Commands {\n" + members + "\n}\n";
    }

    static String file(String content) {
        return IMPORTS + content;
    }

    static List<Long> markedLines(String source) {
        List<String> lines = source.lines().toList();
        return IntStream.range(0, lines.size())
                       .filter(line -> lines.get(line).contains(MARKER))
                       .mapToObj(line -> line + 1L)
                       .toList();
    }
}
