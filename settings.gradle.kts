pluginManagement {
    plugins {
        kotlin("jvm") version "2.3.0"
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
rootProject.name = "Imperat"

include("core")
include("processor")
include("bukkit")
include("bukkit-smoke")
include("bungee")
include("velocity")
include("brigadier")
include("adventure")
include("cli")
include("minestom")
include("jda")
include("benchmarks")
include("hytale")