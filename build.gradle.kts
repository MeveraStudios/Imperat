plugins {
    `java-library`
    id("com.vanniktech.maven.publish") version "0.33.0"
    kotlin("jvm") version "2.3.0" apply false
}

val baseVersion = "4.5.0"

// The release that checkApiCompatibility compares the public API with. Raise it to the latest release, and empty
// gradle/accepted-api-breaks.txt, once that release is on Maven Central: not earlier, or the check cannot download it
// and the release build fails.
extra["apiBaselineVersion"] = "4.5.0"

val releaseSnapshots = true
val isSnapshot = System.getenv("SNAPSHOT_BUILD") == "true"
val rootJavaVersion = 21

// Modules that only test the others: never published and without an API to keep compatible.
val unpublishedModules = setOf("benchmarks", "bukkit-smoke")
val localPublicationTaskNames = setOf(
    "publishToMavenLocal",
    "publishCoreAndJdaToMavenLocal"
)
val isLocalPublication = gradle.startParameter.taskNames.any { taskName ->
    taskName.substringAfterLast(':') in localPublicationTaskNames
}

tasks.register("printReleaseSnapshots") {
    doLast {
        println("releaseSnapshots=$releaseSnapshots")
    }
}

tasks.register("printVersion") {
    doLast {
        println("baseVersion=$baseVersion")
    }
}

tasks.register("publishCoreAndJdaToMavenLocal") {
    group = "publishing"
    description = "Publishes the core and jda modules to the local Maven repository."
    dependsOn(":core:publishToMavenLocal", ":jda:publishToMavenLocal")
}

allprojects {
    tasks.withType<JavaCompile> {
        options.encoding = "UTF-8"
    }

    group = "studio.mevera"
    version = baseVersion

    if (isSnapshot && releaseSnapshots) {
        version = "$version-SNAPSHOT"
    }

    extra.apply {
        val kyoriVersion = "5.1.1"
        val kyoriPlatformVersion = "4.4.1"

        set("kyori", fun(module: String): String {
            return "net.kyori:adventure-$module:$kyoriVersion"
        })

        set("kyoriPlatform", fun(module: String): String {
            return "net.kyori:adventure-$module:$kyoriPlatformVersion"
        })

        set(
            "KyoriModule", mapOf(
                "API" to "api",
                "MINI_MESSAGE" to "text-minimessage",
                "BUKKIT" to "platform-bukkit",
                "BUNGEE" to "platform-bungeecord",
                "SPONGE" to "platform-spongeapi"
            )
        )
    }
}

java {
    val javaVersion = JavaVersion.toVersion(rootJavaVersion)
    sourceCompatibility = javaVersion
    targetCompatibility = javaVersion
    toolchain.languageVersion.set(JavaLanguageVersion.of(rootJavaVersion))
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(rootJavaVersion)
}

subprojects {
    apply(plugin = "java-library")

    tasks.withType<JavaCompile> {
        options.encoding = "UTF-8"
    }

    if (name in unpublishedModules) {
        return@subprojects
    }

    apply(plugin = "com.vanniktech.maven.publish")
    apply(from = rootProject.file("gradle/api-compatibility.gradle.kts"))

    configure<com.vanniktech.maven.publish.MavenPublishBaseExtension> {
        coordinates(group as String, "imperat-${name}", version as String)

        pom {
            name.set("Imperat")
            description.set("A modern customizable command framework.")
            inceptionYear.set("2024")
            url.set("https://github.com/MeveraStudios/Imperat/")
            licenses {
                license {
                    name.set("MIT")
                    url.set("https://opensource.org/licenses/MIT")
                    distribution.set("https://mit-license.org/")
                }
            }
            developers {
                developer {
                    id.set("mqzn")
                    name.set("Mqzn")
                    url.set("https://github.com/Mqzn/")
                }
                developer {
                    id.set("iiahmedyt")
                    name.set("iiAhmedYT")
                    url.set("https://github.com/iiAhmedYT/")
                }
            }
            scm {
                url.set("https://github.com/MeveraStudios/Imperat/")
                connection.set("scm:git:git://github.com/MeveraStudios/Imperat.git")
                developerConnection.set("scm:git:ssh://git@github.com/MeveraStudios/Imperat.git")
            }
        }

        if (!isLocalPublication
            && (!isSnapshot || (isSnapshot && releaseSnapshots))) {
            publishToMavenCentral()
            signAllPublications()
        }

        tasks.withType<JavaCompile> {
            options.encoding = "UTF-8"
            options.compilerArgs.add("-parameters")
        }
    }
}
