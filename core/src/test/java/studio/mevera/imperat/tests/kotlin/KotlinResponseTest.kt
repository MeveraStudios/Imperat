package studio.mevera.imperat.tests.kotlin

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import studio.mevera.imperat.context.CommandContext
import studio.mevera.imperat.responses.ResponseContentFetcher
import studio.mevera.imperat.responses.ResponseKey
import studio.mevera.imperat.tests.TestCommandSource
import studio.mevera.imperat.tests.TestImperatConfig

/** The calls in here have to compile: a Kotlin lambda without parameters could also stand for one with `it`. */
class KotlinResponseTest {

    private val closed = ResponseKey { "shop.closed" }

    private fun textOf(configure: TestImperatConfig.() -> Unit): String {
        val imperat = TestImperatConfig.builder().apply(configure).build()
        val context = imperat.config().contextFactory.createDummyContext(imperat)
        return imperat.config().responseRegistry.getResponse(closed).getText(context, null)
    }

    private fun sameForAll() = "same"

    private fun perSource(context: CommandContext<TestCommandSource>) = "for " + context.source().name()

    @Test
    fun `texts that are the same for everyone`() {
        assertThat(textOf { response(closed, { "text" }) }).isEqualTo("text")
        assertThat(textOf { response(closed, { "text" }, "time") }).isEqualTo("text")
        assertThat(textOf { response(closed, ::sameForAll, "time") }).isEqualTo("same")
        assertThat(textOf { responses { it.register(closed, { "text" }, "time") } }).isEqualTo("text")
        assertThat(textOf {
            applyOnConfig { it.responseRegistry.registerResponse(closed, { "text" }, ResponseContentFetcher.async(), "time") }
        }).isEqualTo("text")
    }

    @Test
    fun `texts that depend on the source`() {
        assertThat(textOf { contextualResponse(closed, { "for " + it.source().name() }) }).isEqualTo("for CONSOLE")
        assertThat(textOf { contextualResponse(closed, { context -> "for " + context.source().name() }, "time") }).isEqualTo("for CONSOLE")
        assertThat(textOf { contextualResponse(closed, ::perSource, "time") }).isEqualTo("for CONSOLE")
        assertThat(textOf { responses { it.registerContextual(closed, ::perSource) } }).isEqualTo("for CONSOLE")
        assertThat(textOf {
            applyOnConfig {
                it.responseRegistry.registerContextualResponse<TestCommandSource>(
                    closed, { context -> "for " + context.source().name() }, ResponseContentFetcher.async(), "time"
                )
            }
        }).isEqualTo("for CONSOLE")
    }

    @Test
    fun `null keeps the default text`() {
        assertThat(textOf {
            response(closed, { "text" })
            contextualResponse(closed, { null })
        }).isEqualTo("text")
        assertThat(textOf {
            response(closed, { "text" })
            responseContentResolver { key, context, text -> if (context.source().isConsole) "$text of ${key.key}" else null }
        }).isEqualTo("text of shop.closed")
    }
}
