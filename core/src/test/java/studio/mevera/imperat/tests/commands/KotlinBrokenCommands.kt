package studio.mevera.imperat.tests.commands

import studio.mevera.imperat.annotations.types.Execute
import studio.mevera.imperat.annotations.types.Named
import studio.mevera.imperat.annotations.types.PathwayCommand
import studio.mevera.imperat.annotations.types.Processor
import studio.mevera.imperat.annotations.types.RootCommand
import studio.mevera.imperat.annotations.types.SubCommand
import studio.mevera.imperat.context.CommandContext
import studio.mevera.imperat.tests.TestCommandSource

@RootCommand("kbroken")
class KotlinUnknownTypeCommand {

    @SubCommand("give")
    fun give(source: TestCommandSource, @Named("item") item: Thread) {
        source.reply("item=$item")
    }
}

@RootCommand("knosource")
class KotlinMissingSourceCommand {

    @Execute
    fun run(input: String) {
        println(input)
    }
}

class KotlinPathwayMissingSource {

    @PathwayCommand("kpathway run")
    fun run() {
    }
}

@RootCommand("kpathway")
class KotlinPathwayWrongSource {

    @PathwayCommand("kpathway run <input>")
    fun run(input: String) {
        println(input)
    }
}

@RootCommand("kprocessed")
class KotlinProcessorCommand {

    @Processor
    fun before(context: CommandContext<TestCommandSource>) {
        context.source().reply("processed")
    }

    @Execute
    fun run(source: TestCommandSource) {
        source.reply("ran")
    }
}
