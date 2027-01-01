repositories {
    mavenCentral()
    maven { url = uri("https://jitpack.io") }
    maven { url = uri("https://libraries.minecraft.net") }
}

tasks.withType<JavaCompile> {
    sourceCompatibility = "25"
    targetCompatibility = "25"
}

dependencies {
    compileOnly(project(":core"))
    api(project(":adventure"))
    compileOnly("net.minestom:minestom:2026.01.08-1.21.11")

    testImplementation(project(":core"))
    testImplementation("net.minestom:minestom:2026.01.08-1.21.11")
    // What the client reads commands with, see TestClient
    testImplementation("com.mojang:brigadier:1.0.18")
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.1")
    testImplementation("org.assertj:assertj-core:3.24.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.1")
}

val targetJavaVersion = 25
java {
    val javaVersion = JavaVersion.toVersion(targetJavaVersion)
    sourceCompatibility = javaVersion
    targetCompatibility = javaVersion
    if (JavaVersion.current() < javaVersion) {
        toolchain.languageVersion.set(JavaLanguageVersion.of(targetJavaVersion))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    if (targetJavaVersion >= 10 || JavaVersion.current().isJava10Compatible) {
        options.release.set(targetJavaVersion)
    }
}

tasks.test {
    useJUnitPlatform()
}

// Users bring their own Minestom, so the same tests also run on the newest one.
val newestMinestom = configurations.testRuntimeClasspath.get().copyRecursive().apply {
    dependencies.add(project.dependencies.create("net.minestom:minestom:2026.12.17a-26.4.1"))
}

val testNewestMinestom by tasks.registering(Test::class) {
    group = "verification"
    description = "Runs the tests on the newest Minestom instead of the one the module is compiled against."
    useJUnitPlatform()
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().output + sourceSets.main.get().output + newestMinestom
}

tasks.test {
    finalizedBy(testNewestMinestom)
}
