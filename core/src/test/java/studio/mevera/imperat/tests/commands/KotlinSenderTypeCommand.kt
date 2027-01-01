package studio.mevera.imperat.tests.commands

import studio.mevera.imperat.annotations.types.Named
import studio.mevera.imperat.annotations.types.RootCommand
import studio.mevera.imperat.annotations.types.SubCommand
import studio.mevera.imperat.tests.TestCommandSource

/** Only players have one. */
data class Wallet(val owner: String)

@RootCommand("kwallet")
class KotlinSenderTypeCommand {

    @SubCommand("plain")
    fun plain(wallet: Wallet) = Unit

    @SubCommand("suspended")
    suspend fun suspended(wallet: Wallet) = Unit

    @SubCommand("defaults")
    fun defaults(wallet: Wallet, @Named("amount") amount: Int = 5) = Unit

    @SubCommand("everyone")
    suspend fun everyone(source: TestCommandSource, @Named("amount") amount: Int = 5) = Unit
}
