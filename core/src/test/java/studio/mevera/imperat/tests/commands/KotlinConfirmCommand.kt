package studio.mevera.imperat.tests.commands

import studio.mevera.imperat.annotations.types.Confirm
import studio.mevera.imperat.annotations.types.Named
import studio.mevera.imperat.annotations.types.RootCommand
import studio.mevera.imperat.annotations.types.Shortcut
import studio.mevera.imperat.annotations.types.SubCommand
import studio.mevera.imperat.tests.TestCommandSource

@RootCommand("kconfirm")
class KotlinConfirmCommand(private val runs: MutableList<String>) {

    @SubCommand("plain")
    @Confirm
    fun plain(source: TestCommandSource, @Named("input") input: String) {
        runs += "plain $input"
    }

    @SubCommand("default")
    @Shortcut("kconfirmdefault")
    @Confirm
    fun default(source: TestCommandSource, @Named("input") input: String = "hello") {
        runs += "default $input"
    }

    @SubCommand("suspended")
    @Shortcut("kconfirmsuspended")
    @Confirm
    suspend fun suspended(source: TestCommandSource, @Named("input") input: String) {
        runs += "suspended $input"
    }
}
