// JMH benchmarks, see README.md. They live in the main source set, so that every build compiles them.
// Only the jmh task runs them, and no other task depends on it.

repositories {
    mavenCentral()
}

val jmhVersion = "1.37"
val targetJavaVersion = 21

dependencies {
    implementation(project(":core"))
    compileOnly("org.jetbrains:annotations:24.1.0")

    implementation("org.openjdk.jmh:jmh-core:$jmhVersion")
    annotationProcessor("org.openjdk.jmh:jmh-generator-annprocess:$jmhVersion")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(targetJavaVersion))
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(targetJavaVersion)
}

tasks.register<JavaExec>("jmh") {
    group = "verification"
    description = "Runs the JMH benchmarks. Pass JMH options with --args, for example --args=\"ExecutionBenchmark -f 1\"."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("org.openjdk.jmh.Main")

    // Without this JMH drops a benchmark whose setup failed from the results and still exits with success.
    argumentProviders.add(CommandLineArgumentProvider { listOf("-foe", "true") })
}
