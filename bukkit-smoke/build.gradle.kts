import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

plugins {
    id("com.gradleup.shadow") version "8.3.9"
}

// The test plugins that the 'Paper Smoke Test' workflow runs on real servers. ./gradlew :bukkit-smoke:shadowJar builds
// the main one for a server of your own: bukkit-smoke/build/libs/ImperatSmoke.jar
// The other one, ImperatSmokeBootstrap.jar, is a Paper plugin that registers its command in a bootstrapper.

val bootstrap: SourceSet by sourceSets.creating
configurations[bootstrap.implementationConfigurationName].extendsFrom(configurations.implementation.get())
configurations[bootstrap.compileOnlyConfigurationName].extendsFrom(configurations.compileOnly.get())

repositories {
    mavenCentral()
    maven {
        name = "papermc"
        url = uri("https://repo.papermc.io/repository/maven-public/")
    }
    maven {
        url = uri("https://libraries.minecraft.net")
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":bukkit"))
    implementation(project(":brigadier"))
    implementation(project(":adventure"))

    // The oldest server the plugin runs on.
    compileOnly("io.papermc.paper:paper-api:1.20.6-R0.1-SNAPSHOT")
    compileOnly("com.mojang:brigadier:1.0.18")

    testImplementation(bootstrap.output)
    testImplementation("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    testImplementation("com.mojang:brigadier:1.0.18")
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.1")
    testImplementation("org.mockbukkit.mockbukkit:mockbukkit-v1.21:4.101.0")
}

val targetJavaVersion = 21
java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(targetJavaVersion))
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(targetJavaVersion)
}

tasks.withType<ProcessResources>().configureEach {
    val properties = mapOf("version" to project.version)
    inputs.properties(properties)
    filesMatching(listOf("plugin.yml", "paper-plugin.yml")) {
        expand(properties)
    }
}

tasks.shadowJar {
    archiveFileName.set("ImperatSmoke.jar")
}

val bootstrapShadowJar by tasks.registering(ShadowJar::class) {
    group = "shadow"
    description = "Builds the plugin with a bootstrapper."
    archiveFileName.set("ImperatSmokeBootstrap.jar")
    from(bootstrap.output)
    configurations = listOf(project.configurations[bootstrap.runtimeClasspathConfigurationName])
}

tasks.withType<ShadowJar>().configureEach {
    // Imperat only needs Kotlin for commands written in Kotlin.
    exclude("kotlin/**", "META-INF/*.kotlin_module", "META-INF/versions/**/kotlin/**")
}

tasks.test {
    useJUnitPlatform()
    inputs.file("ci/run-self-test.sh")
}
