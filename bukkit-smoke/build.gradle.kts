plugins {
    id("com.gradleup.shadow") version "8.3.9"
}

// The test plugin that the 'Paper Smoke Test' workflow runs on real servers. ./gradlew :bukkit-smoke:shadowJar builds it
// for a server of your own: bukkit-smoke/build/libs/ImperatSmoke.jar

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
    compileOnly("io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT")
    compileOnly("com.mojang:brigadier:1.0.18")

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

tasks.processResources {
    val properties = mapOf("version" to project.version)
    inputs.properties(properties)
    filesMatching("plugin.yml") {
        expand(properties)
    }
}

tasks.shadowJar {
    archiveFileName.set("ImperatSmoke.jar")
    // Imperat only needs Kotlin for commands written in Kotlin.
    exclude("kotlin/**", "META-INF/*.kotlin_module", "META-INF/versions/**/kotlin/**")
}

tasks.test {
    useJUnitPlatform()
    inputs.file("ci/run-self-test.sh")
}
