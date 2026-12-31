package studio.mevera.imperat.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import japicmp.cmp.JApiCmpArchive;
import japicmp.cmp.JarArchiveComparator;
import japicmp.cmp.JarArchiveComparatorOptions;
import japicmp.model.JApiClass;
import me.champeau.gradle.japicmp.report.Severity;
import me.champeau.gradle.japicmp.report.ViolationsGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.spi.ToolProvider;
import java.util.stream.Stream;

/**
 * Compiles an old and a new version of a type called {@code Api} and runs the rule on their differences.
 */
class ApiBreakRuleTest {

    @TempDir
    Path directory;

    @Test
    void reportsRemovedMembers() throws IOException {
        assertBreaks(
                "public class Api { public int size; public Api(int size) {} public Api() {} protected void run(String name) {} }",
                "public class Api { public Api() {} }",
                "Constructor Api(int): CONSTRUCTOR_REMOVED",
                "Field Api.size: FIELD_REMOVED",
                "Method Api.run(java.lang.String): METHOD_REMOVED"
        );
    }

    @Test
    void reportsRemovedClassOnceAndNotItsMembers() throws IOException {
        assertBreaks(
                "public class Api { public static class Old extends Thread implements Cloneable { public void run() {} } }",
                "public class Api { }",
                "Class Api$Old: CLASS_REMOVED"
        );
    }

    @Test
    void reportsNewAbstractMethods() throws IOException {
        assertBreaks(
                "public interface Api { abstract class Base { } }",
                "public interface Api { void run(); abstract class Base { protected abstract void stop(); } }",
                "Method Api$Base.stop(): METHOD_ABSTRACT_ADDED_TO_CLASS",
                "Method Api.run(): METHOD_ADDED_TO_INTERFACE"
        );
    }

    @Test
    void allowsNewDefaultMethodsOverloadsAndTypes() throws IOException {
        assertBreaks(
                "public interface Api { void run(); class Impl implements Api { public void run() {} } }",
                "public interface Api { void run(); default void run(int times) {} static Api create() { return null; }"
                        + " class Impl implements Api { public int runs; public void run() {} public void stop() {} }"
                        + " interface Added { void anything(); } }"
        );
    }

    @Test
    void allowsOnlyOptionalNewAnnotationAttributes() throws IOException {
        assertBreaks(
                "public @interface Api { String value(); }",
                "public @interface Api { String value(); String description() default \"\"; int order(); }",
                "Method Api.order(): METHOD_ABSTRACT_ADDED_TO_CLASS"
        );
    }

    @Test
    void allowsMovingMethodToSuperclass() throws IOException {
        assertBreaks(
                "public class Api { public static class Base { } public static class Impl extends Base { public void run() {} } }",
                "public class Api { public static class Base { public void run() {} } public static class Impl extends Base { } }"
        );
    }

    @Test
    void reportsChangedTypeParameters() throws IOException {
        assertBreaks(
                "public class Api<T> { }",
                "public class Api<T extends Number> { }",
                "Class Api: CLASS_GENERIC_TEMPLATE_CHANGED"
        );
    }

    @Test
    void reportsChangesThatOnlyBreakSources() throws IOException {
        assertBreaks(
                "import java.util.*; public class Api { public List<String> names() { return null; }"
                        + " public void add(List<String> names) {} public void load() {} public Set<String> set; }",
                "import java.util.*; public class Api { public List<Integer> names() { return null; }"
                        + " public void add(List<Integer> names) {} public void load() throws Exception {} public Set<Integer> set; }",
                "Field Api.set: FIELD_GENERICS_CHANGED",
                "Method Api.add(java.util.List): METHOD_PARAMETER_GENERICS_CHANGED",
                "Method Api.load(): METHOD_NOW_THROWS_CHECKED_EXCEPTION",
                "Method Api.names(): METHOD_RETURN_TYPE_GENERICS_CHANGED"
        );
    }

    @Test
    void reportsChangedTypeHierarchy() throws IOException {
        assertBreaks(
                "public class Api { public static class A extends java.util.Timer { } public static class B implements Runnable, Cloneable { public void run() {} } }",
                "public class Api { public static class A { } public static final class B implements Runnable { public void run() {} } }",
                "Class Api$A: SUPERCLASS_REMOVED",
                "Class Api$B: CLASS_NOW_FINAL, INTERFACE_REMOVED"
        );
    }

    @Test
    void ignoresMembersThatPluginsCannotReach() throws IOException {
        assertBreaks(
                "public class Api { private int a; int b; private int c() { return 0; } int d() { return 0; } Api(int e) {} public Api() {} static class F { public void g() {} } }",
                "public class Api { private long a; private long c() { return 0; } public Api() {} }"
        );
    }

    @Test
    void reportsMembersThatAreNoLongerVisible() throws IOException {
        assertBreaks(
                "public class Api { public void run() {} protected void stop() {} }",
                "public class Api { protected void run() {} void stop() {} }",
                "Method Api.run(): METHOD_LESS_ACCESSIBLE",
                "Method Api.stop(): METHOD_LESS_ACCESSIBLE"
        );
    }

    @Test
    void acceptsOnlyTheListedChangeOfAnElement() throws IOException {
        String oldApi = "public class Api { public void run() {} public void stop() {} }";
        String newApi = "public class Api { public void run() throws Exception {} public static void stop() {} }";
        ApiBreakRule rule = new ApiBreakRule(Map.of(
                "Method Api.run(): METHOD_NOW_THROWS_CHECKED_EXCEPTION", "loads a file now",
                "Method Api.stop(): METHOD_REMOVED", "a different change of the same method"
        ));

        assertEquals(
                List.of(
                        "accepted Method Api.run(): METHOD_NOW_THROWS_CHECKED_EXCEPTION (loads a file now)",
                        "error Method Api.stop(): METHOD_NOW_STATIC"
                ),
                violations(oldApi, newApi, rule)
        );
    }

    private void assertBreaks(String oldApi, String newApi, String... expected) throws IOException {
        List<String> errors = Stream.of(expected).map(apiBreak -> Severity.error + " " + apiBreak).toList();
        assertEquals(errors, violations(oldApi, newApi, new ApiBreakRule(Map.of())));
    }

    private List<String> violations(String oldApi, String newApi, ApiBreakRule rule) throws IOException {
        Path oldJar = jar(oldApi, "old");
        Path newJar = jar(newApi, "new");

        JarArchiveComparatorOptions options = new JarArchiveComparatorOptions();
        options.setClassPathMode(JarArchiveComparatorOptions.ClassPathMode.TWO_SEPARATE_CLASSPATHS);
        List<JApiClass> classes = new JarArchiveComparator(options).compare(
                new JApiCmpArchive(oldJar.toFile(), "old"),
                new JApiCmpArchive(newJar.toFile(), "new")
        );

        ViolationsGenerator generator = new ViolationsGenerator(List.of(), List.of());
        generator.addRule(rule);
        return generator.toViolations(classes).values().stream()
                .flatMap(List::stream)
                .map(violation -> violation.getSeverity() + " " + violation.getHumanExplanation())
                .sorted()
                .toList();
    }

    private Path jar(String api, String version) throws IOException {
        Path source = Files.createDirectories(directory.resolve(version)).resolve("Api.java");
        Path classes = directory.resolve(version + "-classes");
        Path jar = directory.resolve(version + ".jar");
        Files.writeString(source, api);
        run("javac", "-d", classes.toString(), source.toString());
        run("jar", "--create", "--file", jar.toString(), "-C", classes.toString(), ".");
        return jar;
    }

    private static void run(String tool, String... arguments) {
        int result = ToolProvider.findFirst(tool).orElseThrow().run(System.out, System.err, arguments);
        assertEquals(0, result, tool + " failed");
    }
}
