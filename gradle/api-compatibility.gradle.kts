import me.champeau.gradle.japicmp.JapicmpTask
import studio.mevera.imperat.gradle.ApiBreakReport
import studio.mevera.imperat.gradle.ApiBreakRule

// Applied to every published module. checkApiCompatibility compares the module with its last release and fails when a
// plugin compiled against that release would no longer link or compile. Run it for one module with
// ./gradlew :core:checkApiCompatibility, the report is build/reports/api-compatibility/breaks.md. A new module has no last
// release to compare with: disable the task in its build file until the baseline contains it.
//
// Types and members marked @ApiStatus.Internal are left out, so marking a released one counts as removing it. The
// package context.internal is not left out, because it contains types that plugins do use, like ContextFactory. What a
// public type inherits from an internal or package-private type is part of the public type, and is compared with it:
// PredicateField.TAG is API, although the package-private interface PredicateFields declares it.
//
// A passing check does not prove that nothing breaks. Among the things that it does not notice are:
// - an annotation that may be used in fewer places (@Target), only once (no @Repeatable) or not at runtime (@Retention)
// - an abstract method marked @ApiStatus.Internal that is added to a type that plugins can implement
// - other type arguments of a superclass or interface, like ArgumentType<S, Integer> instead of ArgumentType<S, String>,
//   and other generic types in a member that moves to or from a supertype
// - an override that returns something more specific than the type argument its supertype returned before
// - a field that gets the same name as another field that the type inherits, which makes the name ambiguous in sources
// - a protected method that becomes public: plugins that override it as protected no longer compile
// - a method that is added or removed while an interface of its type has a static method with the same signature
// - changes of a protected nested type that becomes public in the same release
// - a constant with a new value (compiled plugins keep the old one), and every other change of behaviour

val baselineVersion = rootProject.extra["apiBaselineVersion"] as String
val acceptedBreaksFile = rootProject.file("gradle/accepted-api-breaks.txt")

fun baselineOf(module: String): Dependency = dependencies.create("studio.mevera:imperat-$module:$baselineVersion")

val baseline = configurations.create("apiBaseline") {
    isCanBeConsumed = false
    isTransitive = false
    dependencies.add(baselineOf(project.name))
}

// What the module compiles against, with the other Imperat modules in the version of the baseline.
val baselineClasspath = configurations.create("apiBaselineClasspath") {
    isCanBeConsumed = false
    attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_API))
    withDependencies {
        configurations["compileClasspath"].allDependencies.forEach { dependency ->
            add(if (dependency is ProjectDependency) baselineOf(dependency.name) else dependency)
        }
    }
}

/** The reason for each accepted break of this module. */
fun readAcceptedBreaks(): Map<String, String> = acceptedBreaksFile.readLines()
    .filterNot { it.isBlank() || it.startsWith("#") }
    .map { line ->
        val entry = line.split("|").map(String::trim)
        require(entry.size == 3 && entry.none(String::isEmpty)) {
            "Expected '<module> | <break> | <reason>' in $acceptedBreaksFile but found: $line"
        }
        entry
    }
    .filter { (module) -> module == project.name }
    .associate { (_, apiBreak, reason) -> apiBreak to reason }

val checkApiCompatibility = tasks.register<JapicmpTask>("checkApiCompatibility") {
    group = "verification"
    description = "Fails if the public API is not compatible with Imperat $baselineVersion."

    val reports = layout.buildDirectory.dir("reports/api-compatibility")

    oldArchives.from(baseline)
    oldClasspath.from(baseline, baselineClasspath)
    newArchives.from(tasks.named("jar"))
    newClasspath.from(tasks.named("jar"), configurations.named("compileClasspath"))

    accessModifier.set("protected")
    annotationExcludes.add("@" + ApiBreakRule.INTERNAL)

    // Do not add one of japicmp's own reports, like htmlOutputFile. It drops what japicmp considers unchanged before
    // ApiBreakRule sees it, and that includes an annotation attribute that lost its default.
    inputs.file(acceptedBreaksFile).withPathSensitivity(PathSensitivity.NONE)
    richReport {
        title.set(project.name)
        description.set("imperat-${project.name} compared with $baselineVersion")
        destinationDir.set(reports)
        reportName.set("breaks.md")
        renderer(ApiBreakReport::class.java)
        addRule(ApiBreakRule::class.java, readAcceptedBreaks())
    }
}

tasks.named("check") {
    dependsOn(checkApiCompatibility)
}
