package studio.mevera.imperat.processor;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;

/** Runs the processor on every command of core's own tests. */
class CoreCommandsTest {

    private static final Path SOURCES = Path.of(System.getProperty("imperat.core.test.sources"));
    private static final Pattern CLASS = Pattern.compile("^(?!\\s*\\*).*\\bclass (\\w+)");

    /** By the path of the source file. */
    private static final Map<Path, List<Diagnostic<? extends JavaFileObject>>> PROBLEMS = new TreeMap<>();

    @BeforeAll
    static void compile() throws IOException {
        List<JavaFileObject> sources = new ArrayList<>();
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).sorted().toList()) {
                sources.add(Compilation.file(SOURCES.relativize(file).toString().replace(".java", ""), Files.readString(file)));
            }
        }
        assertThat(sources).hasSizeGreaterThan(200);

        Compilation checked = Compilation.compile(sources, List.of(new ImperatProcessor()),
                "-proc:only", "-Xmaxwarns", "10000", "-Xmaxerrs", "10000");
        for (var problem : checked.problems()) {
            if (problem.getCode().endsWith(".proc.messager")) {
                Path file = Path.of(problem.getSource().toUri().getPath().substring(1));
                PROBLEMS.computeIfAbsent(file, path -> new ArrayList<>()).add(problem);
            } else {
                assertThat(problem.getKind()).as(problem.toString()).isNotEqualTo(Diagnostic.Kind.ERROR);
            }
        }
    }

    @Test
    void onlyReportsCommandsThatAreBrokenOnPurpose() {
        assertThat(PROBLEMS.keySet()).extracting(file -> file.getFileName().toString()).containsExactlyInAnyOrder(
                "BrokenCommandClassTest.java",
                "BrokenCommandCleanupTest.java",
                "InvalidGreedyInMiddle.java",
                "InvalidGreedyWithOptional.java",
                "ReadAsRegistrationTest.java",
                // A mode on a number, which works only with the argument type that the test registers.
                "StringModeTest.java"
        );
    }

    @Test
    void everythingItReportsCannotBeRegistered() throws Exception {
        for (var entry : PROBLEMS.entrySet()) {
            List<String> lines = Files.readAllLines(SOURCES.resolve(entry.getKey()));
            for (var problem : entry.getValue()) {
                Class<?> broken = classAt(entry.getKey(), lines, (int) problem.getLineNumber() - 1);
                // A second root is only a problem for the class around it.
                assertThat(Stream.of(broken, broken.getEnclosingClass()))
                        .as(problem.toString())
                        .anyMatch(type -> type != null && !canBeRegistered(type));
            }
        }
    }

    /** The class that a line belongs to: the one that is annotated there, or else the one declared last. */
    private static Class<?> classAt(Path file, List<String> lines, int line) throws ClassNotFoundException {
        int declaration = line;
        while (lines.get(declaration).strip().startsWith("@")) {
            declaration++;
        }
        while (!CLASS.matcher(lines.get(declaration)).find()) {
            declaration--;
        }
        Matcher name = CLASS.matcher(lines.get(declaration));
        assertThat(name.find()).isTrue();

        Class<?> outer = Class.forName(file.toString().replace(".java", "").replace('/', '.'));
        return Stream.concat(Stream.of(outer), nestedClassesOf(outer))
                       .filter(type -> type.getSimpleName().equals(name.group(1)))
                       .findFirst()
                       .orElseThrow();
    }

    private static Stream<Class<?>> nestedClassesOf(Class<?> outer) {
        return Stream.of(outer.getDeclaredClasses()).flatMap(type -> Stream.concat(Stream.of(type), nestedClassesOf(type)));
    }

    private static boolean canBeRegistered(Class<?> type) {
        TestImperat imperat = TestImperatConfig.builder().build();
        try {
            imperat.registerCommand(type);
            return true;
        } catch (RuntimeException expected) {
            return false;
        }
    }
}
