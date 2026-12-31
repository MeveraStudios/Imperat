package studio.mevera.imperat.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import japicmp.cmp.JApiCmpArchive;
import japicmp.cmp.JarArchiveComparator;
import japicmp.cmp.JarArchiveComparatorOptions;
import japicmp.filter.AnnotationBehaviorFilter;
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
    void allowsAnythingInNewTypes() throws IOException {
        assertBreaks(
                "public class Api { public static int count; }",
                "public class Api { public static int count;"
                        + " public static class Names extends java.util.ArrayList<String> { }"
                        + " public static abstract class Task implements Runnable { }"
                        + " public static class Impl extends Api { public static int count; } }"
        );
    }

    @Test
    void allowsClassesToInheritImplementedMethods() throws IOException {
        assertBreaks(
                "public class Api { public static class Task { } public static class Names { } public static abstract class Base { }"
                        + " public static class Impl implements Runnable { public void run() {} } public static class Loop { }"
                        + " public interface Looping extends Runnable { default void run() {} } }",
                "public class Api { public static class Task extends Impl { } public static class Names extends java.util.ArrayList<String> { }"
                        + " public static abstract class Base extends java.util.ArrayList<String> { }"
                        + " public static class Impl implements Runnable { public void run() {} } public static class Loop implements Looping, Runnable { }"
                        + " public interface Looping extends Runnable { default void run() {} } }"
        );
    }

    @Test
    void reportsNewInheritedAbstractMethods() throws IOException {
        assertBreaks(
                "public interface Api { abstract class Task { } abstract class Impl extends Base { } abstract class Kept implements Runnable { public void run() {} } }"
                        + " abstract class Base { }",
                "public interface Api extends Runnable { abstract class Task implements Runnable { } abstract class Impl extends Base { }"
                        + " abstract class Kept implements Runnable { } }"
                        + " abstract class Base { protected abstract void stop(int code); }",
                "Class Api$Impl: INHERITED_ABSTRACT_METHOD_ADDED Base.stop(int)",
                "Class Api$Kept: INHERITED_ABSTRACT_METHOD_ADDED java.lang.Runnable.run()",
                "Class Api$Task: INHERITED_ABSTRACT_METHOD_ADDED java.lang.Runnable.run()",
                "Class Api: INHERITED_ABSTRACT_METHOD_ADDED java.lang.Runnable.run()",
                "Method Api$Kept.run(): METHOD_REMOVED"
        );
    }

    @Test
    void allowsMovingAbstractMethodToSuperInterface() throws IOException {
        assertBreaks(
                "public class Api { public interface Task { void run(); } public static abstract class Impl implements Task { } }",
                "public class Api { public interface Runner { void run(); } public interface Task extends Runner { }"
                        + " public static abstract class Impl implements Task { } }"
        );
    }

    @Test
    void allowsNewAbstractMethodsWherePluginsCannotImplementThem() throws IOException {
        assertBreaks(
                "public sealed interface Api { final class Impl implements Api { } enum Mode { A, B; public void run() {} } }",
                "public sealed interface Api { void run(); final class Impl implements Api { public void run() {} }"
                        + " enum Mode implements Runnable { A { public void stop() {} }, B { public void stop() {} };"
                        + " public void run() {} public abstract void stop(); } }"
        );
    }

    @Test
    void reportsNewAbstractMethodOfSealedTypeInItsOpenSubtype() throws IOException {
        assertBreaks(
                "public sealed interface Api { non-sealed abstract class Base implements Api { } }",
                "public sealed interface Api { void run(); non-sealed abstract class Base implements Api { } }",
                "Class Api$Base: INHERITED_ABSTRACT_METHOD_ADDED Api.run()"
        );
    }

    @Test
    void reportsTypesThatPluginsCanNoLongerExtend() throws IOException {
        assertBreaks(
                "public class Api { public static class Base { } public static final class Closed { } public enum Mode { A { }, B } }",
                "public class Api { public static sealed class Base { } public static final class Impl extends Base { }"
                        + " public static sealed class Closed { } public static final class More extends Closed { } public enum Mode { A, B } }",
                "Class Api$Base: CLASS_NOW_SEALED"
        );
    }

    @Test
    void allowsOpeningSealedType() throws IOException {
        assertBreaks(
                "public sealed interface Api extends Runnable { final class Impl implements Api { public void run() {} } }",
                "public interface Api extends Runnable { final class Impl implements Api { public void run() {} } }"
        );
    }

    @Test
    void ignoresInheritedInternalMethods() throws IOException {
        assertBreaks(
                "public class Api { public interface Base { } public interface Sub extends Base { } }",
                "public class Api { public interface Base { @org.jetbrains.annotations.ApiStatus.Internal void sync(); }"
                        + " public interface Sub extends Base { } }"
        );
    }

    @Test
    void allowsImplementingAbstractMethod() throws IOException {
        assertBreaks(
                "public interface Api { void run(); void stop(); abstract class Base { public abstract void close(); }"
                        + " sealed interface Closed { void open(); } final class Impl implements Closed { public void open() {} } }",
                "public interface Api { void run(); default void stop() {} abstract class Base { public void close() {} }"
                        + " sealed interface Closed { default void open() {} } final class Impl implements Closed { } }"
        );
    }

    @Test
    void reportsInterfaceThatCanNoLongerBeLambda() throws IOException {
        assertBreaks(
                "public interface Api { void run(); boolean equals(Object other); interface Sub extends Api { } }",
                "public interface Api { default void run() {} boolean equals(Object other); interface Sub extends Api { } }",
                "Class Api$Sub: INTERFACE_NO_LONGER_FUNCTIONAL",
                "Class Api: INTERFACE_NO_LONGER_FUNCTIONAL"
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
    void reportsRemovedDefaultOfAnnotationAttribute() throws IOException {
        assertBreaks(
                "public @interface Api { String[] examples() default {}; }",
                "public @interface Api { String[] examples(); }",
                "Method Api.examples(): ANNOTATION_DEFAULT_REMOVED"
        );
    }

    @Test
    void allowsNewOrChangedDefaultOfAnnotationAttribute() throws IOException {
        assertBreaks(
                "public @interface Api { String value(); int order() default 0; }",
                "public @interface Api { String value() default \"\"; int order() default 1; }"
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
                "Class Api$A: SUPERCLASS_REMOVED java.util.Timer -> java.lang.Object",
                "Class Api$B: CLASS_NOW_FINAL, INTERFACE_REMOVED java.lang.Cloneable"
        );
    }

    @Test
    void namesMembersRemovedFromHiddenSuperclass() throws IOException {
        assertBreaks(
                "public class Api extends Base { public void own() {} }"
                        + " class Base extends Root { public int size; public int kept; protected void stop(String why) {} public void own() {} }"
                        + " class Root { public void run() {} public void pause() {} void hidden() {} }",
                "public class Api extends Base { public void own() {} }"
                        + " class Base extends Root { public int kept; }"
                        + " class Root { public void pause() {} }",
                "Class Api: FIELD_REMOVED_IN_SUPERCLASS size, METHOD_REMOVED_IN_SUPERCLASS run(),"
                        + " METHOD_REMOVED_IN_SUPERCLASS stop(java.lang.String)"
        );
    }

    @Test
    void namesMethodRemovedTogetherWithItsOverride() throws IOException {
        assertBreaks(
                "public class Api { public void run() {} public static class Impl extends Api { public void run() {} } }",
                "public class Api { public static class Impl extends Api { } }",
                "Class Api$Impl: METHOD_REMOVED_IN_SUPERCLASS run()",
                "Method Api.run(): METHOD_REMOVED"
        );
    }

    @Test
    void ignoresMethodRemovedFromSuperclassThatTypeDidNotHaveBefore() throws IOException {
        assertBreaks(
                "public class Api { public static class Base { } public static class Other extends Base { public void run() {} }"
                        + " public static class Impl extends Base { } }",
                "public class Api { public static class Base { } public static class Other extends Base { }"
                        + " public static class Impl extends Other { } }",
                "Method Api$Other.run(): METHOD_REMOVED"
        );
    }

    @Test
    void namesChangedTypes() throws IOException {
        assertBreaks(
                "public class Api { public int size; public void run() {} }",
                "public class Api { public long size; public String run() { return null; } }",
                "Field Api.size: FIELD_TYPE_CHANGED int -> long",
                "Method Api.run(): METHOD_RETURN_TYPE_CHANGED void -> java.lang.String"
        );
    }

    @Test
    void reportsRemovedMethodWithoutItsBridge() throws IOException {
        assertBreaks(
                "public class Api implements java.util.function.Consumer<String> { public void accept(String name) {} }",
                "public class Api { }",
                "Class Api: INTERFACE_REMOVED java.util.function.Consumer",
                "Method Api.accept(java.lang.String): METHOD_REMOVED"
        );
    }

    @Test
    void ignoresChangesOfWhatWasNotVisibleBefore() throws IOException {
        assertBreaks(
                "public class Api { void load() {} static abstract class Task { } @interface Info { int order() default 0; } }",
                "public class Api { public void load() throws Exception {} public static abstract class Task implements Runnable { }"
                        + " public @interface Info { int order(); } }"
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

    @Test
    void acceptingRemovedInterfaceDoesNotAcceptAnother() throws IOException {
        String oldApi = "public class Api implements Runnable, Cloneable { public void run() {} }";
        ApiBreakRule rule = new ApiBreakRule(Map.of("Class Api: INTERFACE_REMOVED java.lang.Cloneable", "was never cloneable"));

        assertEquals(
                List.of("accepted Class Api: INTERFACE_REMOVED java.lang.Cloneable (was never cloneable)"),
                violations(oldApi, "public class Api implements Runnable { public void run() {} }", rule)
        );
        assertEquals(
                List.of("error Class Api: INTERFACE_REMOVED java.lang.Cloneable, INTERFACE_REMOVED java.lang.Runnable"),
                violations(oldApi, "public class Api { public void run() {} }", rule)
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
        options.getFilters().getExcludes().add(new AnnotationBehaviorFilter("@" + ApiBreakRule.INTERNAL));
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
        Path annotation = source.resolveSibling("ApiStatus.java");
        Files.writeString(source, api);
        Files.writeString(annotation, "package org.jetbrains.annotations; public class ApiStatus { public @interface Internal { } }");
        run("javac", "-d", classes.toString(), source.toString(), annotation.toString());
        run("jar", "--create", "--file", jar.toString(), "-C", classes.toString(), ".");
        return jar;
    }

    private static void run(String tool, String... arguments) {
        int result = ToolProvider.findFirst(tool).orElseThrow().run(System.out, System.err, arguments);
        assertEquals(0, result, tool + " failed");
    }
}
