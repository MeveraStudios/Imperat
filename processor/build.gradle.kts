// An annotation processor that reports broken commands while they are compiled. It knows the annotations of core only
// by name, so that nothing has to be on the processor path but this module.

evaluationDependsOn(":core")

repositories {
    mavenCentral()
}

val coreTests = rootProject.project(":core").extensions.getByType<SourceSetContainer>()["test"]

dependencies {
    // The tests register what the processor complains about, and check it against the commands of core's own tests.
    testImplementation(project(":core"))
    testImplementation(coreTests.output)
    testImplementation("org.jetbrains:annotations:24.1.0")
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.1")
    testImplementation("org.assertj:assertj-core:3.27.7")
    testImplementation("org.mockito:mockito-core:5.8.0")
    testRuntimeOnly("org.jetbrains.kotlin:kotlin-reflect:2.3.10")
    testRuntimeOnly("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.7.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.1")
}

val targetJavaVersion = 21
java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(targetJavaVersion))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(targetJavaVersion)
}

tasks.test {
    useJUnitPlatform()

    val coreTestSources = project(":core").layout.projectDirectory.dir("src/test/java")
    inputs.dir(coreTestSources).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("imperat.core.test.sources", coreTestSources.asFile.path)
}

// There is no release to compare with before 4.5.0 is the baseline, see gradle/api-compatibility.gradle.kts.
tasks.named("checkApiCompatibility") {
    enabled = false
}
