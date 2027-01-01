package studio.mevera.imperat.tests.kotlin

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import studio.mevera.imperat.CommandParsingMode
import studio.mevera.imperat.providers.SourceProvider
import studio.mevera.imperat.tests.TestCommandSource
import studio.mevera.imperat.tests.TestImperatConfig
import studio.mevera.imperat.tests.commands.KotlinSenderTypeCommand
import studio.mevera.imperat.tests.commands.Wallet

/** Kotlin handlers, with default values or suspending ones too, are left out for the senders they do not take. */
class KotlinSenderTypeTest {

    private val imperat = TestImperatConfig.builder()
        .sourceProvider(Wallet::class.java, SourceProvider.onlyFor({ !it.isConsole }, { Wallet("Ann") }))
        .applyOnConfig {
            it.setCommandParsingMode(CommandParsingMode.KOTLIN)
            it.setCoroutineScope(CoroutineScope(Dispatchers.Default))
        }
        .build()
        .also { it.registerCommand(KotlinSenderTypeCommand()) }

    private val player = object : TestCommandSource(System.out) {
        override fun isConsole() = false
    }

    @Test
    fun `only the handlers for the sender are suggested`() {
        assertThat(imperat.autoComplete(TestCommandSource(System.out), "kwallet ").join()).containsExactly("everyone")
        assertThat(imperat.autoComplete(player, "kwallet ").join())
            .containsExactlyInAnyOrder("plain", "suspended", "defaults", "everyone")
    }
}
