package studio.mevera.imperat.tests.commands

import studio.mevera.imperat.annotations.types.Async
import studio.mevera.imperat.annotations.types.Execute
import studio.mevera.imperat.annotations.types.Named
import studio.mevera.imperat.annotations.types.RootCommand
import studio.mevera.imperat.annotations.types.SubCommand
import studio.mevera.imperat.annotations.types.Switch
import studio.mevera.imperat.tests.TestCommandSource

@RootCommand("kdef")
class KotlinDefaultCommand {

    @Execute
    fun run(source: TestCommandSource, @Named("input") input: String = "hello") {
        source.reply("input=$input")
    }

    @SubCommand("async")
    @Async
    fun async(source: TestCommandSource, @Named("input") input: String = "hello") {
        source.reply("input=$input thread=${Thread.currentThread().name}")
    }

    @SubCommand("switch")
    fun switch(source: TestCommandSource, @Named("input") input: String = "hello", @Switch("silent") silent: Boolean) {
        source.reply("input=$input silent=$silent")
    }
}
