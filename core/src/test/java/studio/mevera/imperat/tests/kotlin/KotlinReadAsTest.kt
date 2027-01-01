package studio.mevera.imperat.tests.kotlin

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import studio.mevera.imperat.CommandParsingMode
import studio.mevera.imperat.annotations.types.Execute
import studio.mevera.imperat.annotations.types.ReadAs
import studio.mevera.imperat.annotations.types.RootCommand
import studio.mevera.imperat.command.arguments.StringMode
import studio.mevera.imperat.tests.TestCommandSource
import studio.mevera.imperat.tests.TestImperatConfig

/** A Kotlin parameter that may be absent keeps its string mode. */
class KotlinReadAsTest {

    private val imperat = TestImperatConfig.builder()
        .applyOnConfig { it.setCommandParsingMode(CommandParsingMode.KOTLIN) }
        .build()
        .also { it.registerCommand(NullableName()) }

    @Test
    fun `a nullable parameter keeps its mode`() {
        assertThat(imperat.execute(TestCommandSource(System.out), "knull 'a'").hasFailed()).isFalse()
        assertThat(imperat.execute(TestCommandSource(System.out), "knull \"a\"").hasFailed()).isTrue()
    }

    @RootCommand("knull")
    class NullableName {

        @Execute
        fun run(source: TestCommandSource, @ReadAs(StringMode.SINGLE_QUOTED_ONLY) name: String?) {
        }
    }
}
