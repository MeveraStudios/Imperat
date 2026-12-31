package studio.mevera.imperat.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import japicmp.cmp.JApiCmpArchive;
import japicmp.cmp.JarArchiveComparator;
import japicmp.cmp.JarArchiveComparatorOptions;
import japicmp.filter.AnnotationBehaviorFilter;
import japicmp.filter.AnnotationClassFilter;
import japicmp.filter.AnnotationFieldFilter;
import japicmp.filter.Filter;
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
    void reportsNewAbstractMethodThatPluginsCannotImplement() throws IOException {
        assertBreaks(
                "public abstract class Api { }",
                "public abstract class Api { abstract void run(); }",
                "Class Api: INHERITED_ABSTRACT_METHOD_ADDED Api.run()"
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
                        + " public static abstract class Turns { } public static abstract class Laps { } public static abstract class Sink { }"
                        + " public static class Impl implements Runnable { public void run() {} } public static class Loop { }"
                        + " public interface Looping extends Runnable { default void run() {} } }",
                "public class Api { public static class Task extends Impl { } public static class Names extends java.util.ArrayList<String> { }"
                        + " public static abstract class Turns implements Looping, Runnable { }"
                        + " public static abstract class Laps implements Runnable, Looping { }"
                        + " public static abstract class Sink implements java.util.function.Consumer<String> { public void accept(String name) {} }"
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
    void allowsRepeatingInheritedAbstractMethodOrNot() throws IOException {
        String inherited = "public class Api { public static abstract class Task implements Runnable { } public interface Loop extends Runnable { } }";
        String repeated = "public class Api { public static abstract class Task implements Runnable { public abstract void run(); }"
                                  + " public interface Loop extends Runnable { void run(); } }";
        assertBreaks(inherited, repeated);
        assertBreaks(repeated, inherited);
    }

    @Test
    void reportsAbstractMethodThatNarrowsInheritedOne() throws IOException {
        assertBreaks(
                "public class Api { interface Named { Object name(); } public static abstract class Base implements Named { } }",
                "public class Api { interface Named { Object name(); } public static abstract class Base implements Named { public abstract String name(); } }",
                "Class Api$Base: METHOD_RETURN_TYPE_CHANGED name() java.lang.Object -> java.lang.String"
        );
    }

    @Test
    void reportsAbstractMethodBehindBridge() throws IOException {
        String types = "interface Named { Object name(); } interface Titled extends Named { String name(); }";
        assertBreaks(
                "public class Api { " + types + " public static abstract class Base { } public interface Sub { } }",
                "public class Api { " + types + " public static abstract class Base implements Titled { } public interface Sub extends Titled { } }",
                "Class Api$Base: INHERITED_ABSTRACT_METHOD_ADDED Api$Titled.name()",
                "Class Api$Sub: INHERITED_ABSTRACT_METHOD_ADDED Api$Titled.name()"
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
    void allowsMovingMembersToInterface() throws IOException {
        assertBreaks(
                "public class Api { public interface Task { } public static class Impl implements Task { public static final int LIMIT = 1; public void run() {} } }",
                "public class Api { public interface Task { int LIMIT = 1; default void run() {} } public static class Impl implements Task { } }"
        );
    }

    @Test
    void allowsMovingMembersToAndFromHiddenSuperclass() throws IOException {
        String own = "import java.util.*; public class Api<E> { public List<E> all() throws java.io.IOException { return null; }"
                             + " public void add(int... numbers) {} protected Set<String> names; }";
        String inherited = "import java.util.*; public class Api<E> extends Base<E> { } class Base<T> { protected Set<String> names;"
                                   + " public List<T> all() throws java.io.IOException { return null; } public void add(int... numbers) {} }";
        assertBreaks(own, inherited);
        assertBreaks(inherited, own);
    }

    @Test
    void reportsMethodThatChangesWhileItMovesToHiddenSuperclass() throws IOException {
        assertBreaks(
                "public class Api { public void run() {} }",
                "public class Api extends Base { } class Base { public void run() throws java.io.IOException {} }",
                "Class Api: METHOD_NOW_THROWS_CHECKED_EXCEPTION run() java.io.IOException"
        );
    }

    @Test
    void reportsFieldThatMovedWithAnotherType() throws IOException {
        assertBreaks(
                "public class Api { public interface Task { } public static class Impl implements Task { public static final int LIMIT = 1; } }",
                "public class Api { public interface Task { long LIMIT = 1; } public static class Impl implements Task { } }",
                "Class Api$Impl: FIELD_TYPE_CHANGED LIMIT int -> long"
        );
    }

    @Test
    void reportsRemovedOverrideThatOfferedMore() throws IOException {
        String base = "public static class Base { protected void run() {} public void load() throws Exception {} public Object name() { return null; }"
                              + " public void same() {} }";
        assertBreaks(
                "public class Api { " + base + " public static class Impl extends Base { public void run() {} public void load() {}"
                        + " public String name() { return null; } public void same() {} } }",
                "public class Api { " + base + " public static class Impl extends Base { } }",
                "Class Api$Impl: METHOD_LESS_ACCESSIBLE run(), METHOD_NOW_THROWS_CHECKED_EXCEPTION load() java.lang.Exception,"
                        + " METHOD_RETURN_TYPE_CHANGED name() java.lang.String -> java.lang.Object"
        );
    }

    @Test
    void reportsNewOverrideThatAllowsLess() throws IOException {
        String base = "public static class Base { public void run() {} public void load() throws Exception {} public Object name() { return null; } }";
        assertBreaks(
                "public class Api { " + base + " public static class Impl extends Base { } }",
                "public class Api { " + base + " public static class Impl extends Base { public final void run() {} public void load() {}"
                        + " public String name() { return null; } } }",
                "Class Api$Impl: METHOD_NOW_FINAL run(), METHOD_NO_LONGER_THROWS_CHECKED_EXCEPTION load() java.lang.Exception,"
                        + " METHOD_RETURN_TYPE_CHANGED name() java.lang.Object -> java.lang.String"
        );
    }

    @Test
    void allowsFinalMethodsWherePluginsCannotOverrideThem() throws IOException {
        assertBreaks(
                "public final class Api extends Base { } class Base { public void run() {} }",
                "public final class Api extends Base { } class Base { public final void run() {} }"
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
    void namesMembersRemovedFromHiddenInterface() throws IOException {
        assertBreaks(
                "public class Api { public interface Field extends Fields { } public static abstract class Impl implements Fields { public void stop() {} } }"
                        + " interface Fields extends Root { int NAME = 1; int TAG = 2; default void run() {} static void unreachable() {} }"
                        + " interface Root { String ALL = null; void stop(); void keep(); }",
                "public class Api { public interface Field extends Fields { } public static abstract class Impl implements Fields { public void stop() {} } }"
                        + " interface Fields extends Root { int NAME = 1; }"
                        + " interface Root { void keep(); }",
                "Class Api$Field: FIELD_REMOVED_IN_INTERFACE ALL, FIELD_REMOVED_IN_INTERFACE TAG,"
                        + " METHOD_REMOVED_IN_INTERFACE run(), METHOD_REMOVED_IN_INTERFACE stop()",
                "Class Api$Impl: FIELD_REMOVED_IN_INTERFACE ALL, FIELD_REMOVED_IN_INTERFACE TAG, METHOD_REMOVED_IN_INTERFACE run()"
        );
    }

    @Test
    void tellsWhichHiddenTypeLostMember() throws IOException {
        assertBreaks(
                "public class Api extends Base { } class Base implements Task { public void stop() {} } interface Task { default void run() {} }",
                "public class Api extends Base { } class Base implements Task { } interface Task { }",
                "Class Api: METHOD_REMOVED_IN_INTERFACE run(), METHOD_REMOVED_IN_SUPERCLASS stop()"
        );
    }

    @Test
    void namesChangesOfFieldsInheritedFromHiddenTypes() throws IOException {
        assertBreaks(
                "import java.util.*; public class Api extends Base implements Fields { }"
                        + " interface Fields { int LIMIT = 1; List<String> NAMES = null; int SAME = 1; }"
                        + " class Base { public int size; public int count; public int index; protected int kept; protected int same;"
                        + " public final int open = 1; public transient int cache; }",
                "import java.util.*; public class Api extends Base implements Fields { }"
                        + " interface Fields { long LIMIT = 1; List<Integer> NAMES = null; int SAME = 2; }"
                        + " class Base { protected int size; public static int count; public final int index = 1; public int kept; protected int same;"
                        + " public int open; public int cache; }",
                "Class Api: FIELD_GENERICS_CHANGED NAMES, FIELD_LESS_ACCESSIBLE size, FIELD_NOW_FINAL index, FIELD_NOW_STATIC count,"
                        + " FIELD_TYPE_CHANGED LIMIT int -> long"
        );
    }

    @Test
    void namesChangesOfMethodsInheritedFromHiddenTypes() throws IOException {
        assertBreaks(
                "import java.util.*; public class Api extends Base implements Methods { }"
                        + " interface Methods { default int size() { return 0; } default void add(List<String> names) {} }"
                        + " class Base { public void a() {} public void b() {} public static void c() {} public void d() {}"
                        + " public void e() throws java.io.IOException {} public void f(int... numbers) {} public void g() {} public static void h() {}"
                        + " protected void kept(int... numbers) throws IllegalStateException, LinkageError {} }",
                "import java.util.*; public class Api extends Base implements Methods { }"
                        + " interface Methods { default long size() { return 0; } default void add(List<Integer> names) {} }"
                        + " class Base { protected void a() {} public static void b() {} public void c() {} public final void d() {}"
                        + " public void e() {} public void f(int[] numbers) {} public void g() throws java.io.IOException {} public static final void h() {}"
                        + " public void kept(int... numbers) throws IllegalArgumentException, VirtualMachineError {} }",
                "Class Api: METHOD_GENERICS_CHANGED add(java.util.List), METHOD_LESS_ACCESSIBLE a(), METHOD_NOW_FINAL d(), METHOD_NOW_STATIC b(),"
                        + " METHOD_NOW_THROWS_CHECKED_EXCEPTION g() java.io.IOException,"
                        + " METHOD_NO_LONGER_STATIC c(), METHOD_NO_LONGER_THROWS_CHECKED_EXCEPTION e() java.io.IOException,"
                        + " METHOD_NO_LONGER_VARARGS f(int[]), METHOD_RETURN_TYPE_CHANGED size() int -> long"
        );
    }

    @Test
    void reportsHiddenMembersThatAreNoLongerVisible() throws IOException {
        assertBreaks(
                "public class Api extends Base { } class Base { public int size; public void run() {} }",
                "public class Api extends Base { } class Base { int size; void run() {} }",
                "Class Api: FIELD_REMOVED_IN_SUPERCLASS size, METHOD_REMOVED_IN_SUPERCLASS run()"
        );
    }

    @Test
    void reportsFieldHiddenByOneThatPluginsCannotUse() throws IOException {
        String base = "public static class Base { public int size; }";
        assertBreaks(
                "public class Api { " + base + " public static class Impl extends Base { } public static class Other extends Base { } }",
                "public class Api { " + base + " public static class Impl extends Base { int size; }"
                        + " public static class Other extends Base { private int size; } }",
                "Class Api$Impl: FIELD_REMOVED_IN_SUPERCLASS size",
                "Class Api$Other: FIELD_REMOVED_IN_SUPERCLASS size"
        );
    }

    @Test
    void findsFieldNextToOneThatPluginsCannotUse() throws IOException {
        assertBreaks(
                "public class Api extends Base implements Fields { } class Base { static int limit; } interface Fields { int limit = 1; }",
                "public class Api extends Base implements Fields { } class Base { static int limit; } interface Fields { long limit = 1; }",
                "Class Api: FIELD_TYPE_CHANGED limit int -> long"
        );
    }

    @Test
    void reportsHiddenMemberOnlyOnce() throws IOException {
        assertBreaks(
                "public class Api implements Fields { public static class Sub extends Api { } } interface Fields { int TAG = 1; }",
                "public class Api implements Fields { public static class Sub extends Api { } } interface Fields { }",
                "Class Api: FIELD_REMOVED_IN_INTERFACE TAG"
        );
    }

    @Test
    void allowsReplacingHiddenTypes() throws IOException {
        assertBreaks(
                "public class Api extends Base implements Fields { } interface Fields { int TAG = 1; }"
                        + " class Base implements Runnable { public Object name() { return null; } public void run() {} }",
                "public class Api implements Runnable { public static final int TAG = 1; public Object name() { return null; } public void run() {} }"
        );
    }

    @Test
    void reportsMoreSpecificReturnTypeOnlyWherePluginsCanOverrideTheMethod() throws IOException {
        String base = "class Base { public Object name() { return null; } }";
        assertBreaks(
                "public class Api extends Base { public static final class Closed extends Base { } } " + base,
                "public class Api extends Base { public String name() { return null; }"
                        + " public static final class Closed extends Base { public String name() { return null; } } } " + base,
                "Class Api: METHOD_RETURN_TYPE_CHANGED name() java.lang.Object -> java.lang.String"
        );
    }

    /**
     * Plugins saw the type argument already, so nothing changes for them.
     */
    @Test
    void allowsOverridesThatReturnTheTypeArgument() throws IOException {
        String supertypes = "public static abstract class Builder<B extends Builder<B>> { public B prefix(String prefix) { return null; }"
                                    + " public abstract B self(); }"
                                    + " public interface Key<K> { K key(); }";
        assertBreaks(
                "public class Api { " + supertypes
                        + " public static abstract class Impl extends Builder<Impl> { } public static class Sub extends Impl { public Impl self() { return this; } }"
                        + " public interface Name extends Key<String> { } }",
                "public class Api { " + supertypes
                        + " public static abstract class Impl extends Builder<Impl> { public Impl prefix(String prefix) { return this; }"
                        + " public Impl self() { return this; } }"
                        + " public static class Sub extends Impl { public Impl self() { return this; } public Impl prefix(String prefix) { return this; } }"
                        + " public interface Name extends Key<String> { String key(); } }"
        );
    }

    /**
     * The new method has a bridge with the old signature, which hides these changes from japicmp.
     */
    @Test
    void reportsMethodReplacedByOneWithMoreSpecificReturnType() throws IOException {
        assertBreaks(
                "import java.util.concurrent.Callable;"
                        + "public class Api implements Callable<Object> { public Object call() throws Exception { return null; }"
                        + " public static class Open implements Callable<Object> { public Object call() { return null; } }"
                        + " public static final class Closed implements Callable<Object> { public Object call() { return null; } } }",
                "import java.util.concurrent.Callable;"
                        + "public class Api implements Callable<Object> { public final String call() { return null; }"
                        + " public static class Open implements Callable<Object> { public String call() { return null; } }"
                        + " public static final class Closed implements Callable<Object> { public String call() { return null; } } }",
                "Class Api$Open: METHOD_RETURN_TYPE_CHANGED call() java.lang.Object -> java.lang.String",
                "Class Api: METHOD_NOW_FINAL call(), METHOD_NO_LONGER_THROWS_CHECKED_EXCEPTION call() java.lang.Exception,"
                        + " METHOD_RETURN_TYPE_CHANGED call() java.lang.Object -> java.lang.String"
        );
    }

    @Test
    void allowsMoreSpecificReturnTypeWithBridgeInSupertype() throws IOException {
        String named = "interface Named { default Object name() { return null; } }";
        assertBreaks(
                "public final class Api implements Titled { } interface Titled extends Named { } " + named,
                "public final class Api implements Titled { } interface Titled extends Named { default String name() { return null; } } " + named
        );
    }

    @Test
    void doesNotTakeAnotherMethodForBridge() throws IOException {
        assertBreaks(
                "public final class Api extends Base implements Methods { } interface Methods { }"
                        + " class Base { public int size() { return 0; } public Object name() { return null; } public Object title() { return null; } }",
                "public final class Api extends Base implements Methods { public String title() { return null; } }"
                        + " interface Methods { static int size() { return 0; } }"
                        + " class Base { public long size() { return 0; } public String name() { return null; } public Object title() { return null; } }",
                "Class Api: METHOD_RETURN_TYPE_CHANGED name() java.lang.Object -> java.lang.String, METHOD_RETURN_TYPE_CHANGED size() int -> long"
        );
    }

    @Test
    void reportsSupertypesLostThroughHiddenTypes() throws IOException {
        assertBreaks(
                "public class Api extends Base { public static class Sub extends Api { } } class Base extends java.util.Timer implements Named { }"
                        + " interface Named extends Cloneable { }",
                "public class Api extends Base { public static class Sub extends Api { } } class Base implements Named { }"
                        + " interface Named { }",
                "Class Api: INTERFACE_REMOVED java.lang.Cloneable, SUPERCLASS_REMOVED java.util.Timer -> Base"
        );
    }

    @Test
    void namesEverySupertypeThatIsLost() throws IOException {
        assertBreaks(
                "public class Api { public static class Root { } public static class Base extends Root { } public static class Impl extends Base { } }",
                "public class Api { public static class Root { } public static class Base extends Root { } public static class Impl { } }",
                "Class Api$Impl: SUPERCLASS_REMOVED Api$Base -> java.lang.Object, SUPERCLASS_REMOVED Api$Root -> java.lang.Object"
        );
    }

    @Test
    void comparesWhatInternalTypesPassOn() throws IOException {
        String internal = "@org.jetbrains.annotations.ApiStatus.Internal ";
        assertBreaks(
                "public class Api { public static class Impl extends Base { } " + internal + "public static class Base {"
                        + " public void run() {} public void stop() {} " + internal + "public void sync() {} } }",
                "public class Api { public static class Impl extends Base { } " + internal + "public static class Base { "
                        + internal + "public void stop() {} } }",
                "Class Api$Impl: METHOD_REMOVED_IN_SUPERCLASS run(), METHOD_REMOVED_IN_SUPERCLASS stop()"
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
    void reportsChangedReturnTypeOfMethodThatBecomesPublic() throws IOException {
        assertBreaks(
                "public class Api { protected void run() {} protected void stop() {} void hidden() {} }",
                "public class Api { public int run() { return 0; } public void stop() {} public int hidden() { return 0; } }",
                "Method Api.run(): METHOD_RETURN_TYPE_CHANGED void -> int"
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
    void reportsMethodRemovedFromHiddenSuperclassWithoutItsBridge() throws IOException {
        String base = " class Base implements java.util.function.Consumer<String> { public void accept(String name) {} }";
        assertBreaks(
                "public class Api extends Base { }" + base,
                "public class Api implements java.util.function.Consumer<String> { public void accept(String name) {} }" + base
        );
        assertBreaks(
                "public class Api extends Base { }" + base,
                "public class Api { }" + base,
                "Class Api: INTERFACE_REMOVED java.util.function.Consumer, METHOD_REMOVED_IN_SUPERCLASS accept(java.lang.String)"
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
        options.getOldClassPath().add(oldJar.toString());
        options.getNewClassPath().add(newJar.toString());
        String internal = "@" + ApiBreakRule.INTERNAL;
        List<Filter> excludes = options.getFilters().getExcludes();
        excludes.add(new AnnotationClassFilter(internal));
        excludes.add(new AnnotationFieldFilter(internal));
        excludes.add(new AnnotationBehaviorFilter(internal));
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
