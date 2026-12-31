package studio.mevera.imperat.tests.kotlin

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import studio.mevera.imperat.CommandParsingMode
import studio.mevera.imperat.ThrowablePrinter
import studio.mevera.imperat.command.Command
import studio.mevera.imperat.command.CommandCoordinator
import studio.mevera.imperat.command.CommandPathway
import studio.mevera.imperat.command.CoroutineCommandCoordinator
import studio.mevera.imperat.command.arguments.Argument
import studio.mevera.imperat.command.arguments.type.ArgumentTypes
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType
import studio.mevera.imperat.context.CommandContext
import studio.mevera.imperat.tests.TestCommandSource
import studio.mevera.imperat.tests.TestImperat
import studio.mevera.imperat.tests.TestImperatConfig
import studio.mevera.imperat.tests.commands.KotlinFutureCommand
import studio.mevera.imperat.tests.commands.Shop
import studio.mevera.imperat.tests.commands.ShopException
import studio.mevera.imperat.util.TypeWrap
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList

/** The sender of a Kotlin handler is told once about a future argument that fails, and its scope survives. */
class KotlinFutureArgumentTest {

    private val messages = CopyOnWriteArrayList<String>()
    private val printed = CopyOnWriteArrayList<Throwable>()
    private val uncaught = CopyOnWriteArrayList<Throwable>()

    /** Has a plain [Job]: one uncaught exception ends every later command. */
    private val scope = CoroutineScope(Dispatchers.Default + Job() + CoroutineExceptionHandler { _, error -> uncaught.add(error) })

    private val sender = object : TestCommandSource(System.out) {
        override fun sendMsg(msg: String) {
            messages.add(msg)
        }
    }

    private val imperat: TestImperat = TestImperatConfig.builder()
        .throwablePrinter(ThrowablePrinter { printed.add(it) })
        .argType(Shop::class.java, object : SimpleArgumentType<TestCommandSource, Shop>() {
            override fun parse(context: CommandContext<TestCommandSource>, argument: Argument<TestCommandSource>, input: String): Shop =
                throw ShopException("no shop named $input")
        })
        .exceptionHandler(ShopException::class.java) { error, context -> context.source().error(error.message!!) }
        .applyOnConfig {
            it.setCommandParsingMode(CommandParsingMode.KOTLIN)
            it.setCoroutineScope(scope)
        }
        .build()

    @AfterEach
    fun cancelScope() = scope.cancel()

    private fun run(line: String) {
        imperat.execute(sender, line)
        runBlocking {
            withTimeout(10_000) {
                val job = scope.coroutineContext[Job]!!
                while (job.children.any()) {
                    job.children.toList().joinAll()
                }
            }
        }
    }

    private fun assertReportedOnce() {
        assertThat(messages).containsExactly("Invalid integer format 'notanint'")
        assertThat(printed).isEmpty()
        assertThat(uncaught).isEmpty()
        assertThat(scope.coroutineContext[Job]!!.isActive).isTrue()
    }

    @ParameterizedTest
    @ValueSource(strings = ["join", "await", "suspended"])
    fun `a handler that lets the failure escape`(subCommand: String) {
        imperat.registerCommand(KotlinFutureCommand())

        run("kfuture $subCommand notanint")

        assertReportedOnce()
    }

    @ParameterizedTest
    @ValueSource(strings = ["join", "await", "suspended"])
    fun `a valid argument`(subCommand: String) {
        imperat.registerCommand(KotlinFutureCommand())

        run("kfuture $subCommand 5")

        assertThat(messages).containsExactly("number=5")
    }

    /** With assertions enabled, a coroutine throws a copy of an exception that has a plain constructor. */
    @Test
    fun `a failure that the coroutine copies`() {
        imperat.registerCommand(KotlinFutureCommand())

        run("kfuture shop closed")

        assertThat(messages).containsExactly("no shop named closed")
        assertThat(uncaught).isEmpty()
        assertThat(scope.coroutineContext[Job]!!.isActive).isTrue()
    }

    @ParameterizedTest
    @ValueSource(strings = ["fail", "failLater"])
    fun `another error of a suspending handler still reaches the scope`(subCommand: String) {
        imperat.registerCommand(KotlinFutureCommand())

        run("kfuture $subCommand 5")

        // Reflection wraps what is thrown before the handler suspends for the first time, and only that.
        val thrown = uncaught.map { error -> generateSequence(error) { it.cause }.last() }
        assertThat(thrown).singleElement().isInstanceOf(IllegalStateException::class.java)
            .extracting { it.message }.isEqualTo("bug in the handler")
    }

    @Test
    fun `a blocking handler run by the coroutine coordinator`() {
        val coordinator: CommandCoordinator<TestCommandSource> = CoroutineCommandCoordinator(scope)
        val number: Argument<TestCommandSource> = Argument.required<TestCommandSource, CompletableFuture<Int>>(
            "number",
            ArgumentTypes.future(object : TypeWrap<CompletableFuture<Int>>() {}, ArgumentTypes.numeric(Int::class.javaObjectType))
        ).build()
        imperat.registerSimpleCommand(
            Command.create(imperat, "blocking")
                .pathway(
                    CommandPathway.builder<TestCommandSource>()
                        .coordinator(coordinator)
                        .arguments(number)
                        .execute { _, context -> context.getArgument<CompletableFuture<Int>>("number")!!.join() }
                )
                .build()
        )

        run("blocking notanint")

        assertReportedOnce()
    }
}
