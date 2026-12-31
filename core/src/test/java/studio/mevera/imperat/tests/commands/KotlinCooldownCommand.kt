package studio.mevera.imperat.tests.commands

import studio.mevera.imperat.annotations.types.Cooldown
import studio.mevera.imperat.annotations.types.Named
import studio.mevera.imperat.annotations.types.RootCommand
import studio.mevera.imperat.annotations.types.Shortcut
import studio.mevera.imperat.annotations.types.SubCommand
import studio.mevera.imperat.tests.TestCommandSource
import java.util.concurrent.TimeUnit

@RootCommand("kcooldown")
class KotlinCooldownCommand {

    @SubCommand("plain")
    @Cooldown(value = 1, unit = TimeUnit.HOURS)
    fun plain(source: TestCommandSource, @Named("input") input: String) {
        source.reply("ran")
    }

    @SubCommand("default")
    @Shortcut("kdefault")
    @Cooldown(value = 1, unit = TimeUnit.HOURS)
    fun default(source: TestCommandSource, @Named("input") input: String = "hello") {
        source.reply("ran")
    }

    @SubCommand("suspended")
    @Shortcut("ksuspended")
    @Cooldown(value = 1, unit = TimeUnit.HOURS)
    suspend fun suspended(source: TestCommandSource, @Named("input") input: String) {
        source.reply("ran")
    }
}
