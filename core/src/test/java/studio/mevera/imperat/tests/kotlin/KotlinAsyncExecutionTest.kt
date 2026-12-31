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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import studio.mevera.imperat.CommandParsingMode
import studio.mevera.imperat.ThrowablePrinter
import studio.mevera.imperat.command.Command
import studio.mevera.imperat.command.CommandPathway
import studio.mevera.imperat.command.CoroutineCommandCoordinator
import studio.mevera.imperat.command.arguments.Argument
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType
import studio.mevera.imperat.context.CommandContext
import studio.mevera.imperat.context.ExecutionResult
import studio.mevera.imperat.tests.TestCommandSource
import studio.mevera.imperat.tests.TestImperat
import studio.mevera.imperat.tests.TestImperatConfig
import studio.mevera.imperat.tests.commands.KotlinAsyncCommand
import studio.mevera.imperat.tests.commands.KotlinFutureCommand
import studio.mevera.imperat.tests.commands.Shop
import studio.mevera.imperat.tests.commands.ShopException
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** `executeAsync` waits for a Kotlin handler as for a Java one, and its failure is reported once. */
class KotlinAsyncExecutionTest {

    private val messages = CopyOnWriteArrayList<String>()
    private val printed = CopyOnWriteArrayList<Throwable>()
    private val uncaught = CopyOnWriteArrayList<Throwable>()
    private val pending = CompletableFuture<String>()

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

    @BeforeEach
    fun register() = imperat.registerCommand(KotlinAsyncCommand(pending))

    @AfterEach
    fun cancelScope() = scope.cancel()

    private fun executeAsync(line: String): CompletableFuture<ExecutionResult<TestCommandSource>> =
        imperat.executeAsync(sender, line).toCompletableFuture()

    private fun <T> CompletableFuture<T>.await(): T = get(10, TimeUnit.SECONDS)

    private fun settleScope() = runBlocking {
        withTimeout(10_000) {
            val job = scope.coroutineContext[Job]!!
            while (job.children.any()) {
                job.children.toList().joinAll()
            }
        }
    }

    private fun assertScopeSurvived() {
        assertThat(uncaught).isEmpty()
        assertThat(scope.coroutineContext[Job]!!.isActive).isTrue()
    }

    @Test
    fun `the result waits for a suspending handler`() {
        val result = executeAsync("kasync suspended")
        assertThat(result).isNotDone()

        pending.complete("done")

        assertThat(result.await().hasFailed()).isFalse()
        assertThat(messages).containsExactly("result=done")
    }

    @Test
    fun `a suspending handler that returns a value`() {
        assertThat(executeAsync("kasync text").await().hasFailed()).isFalse()

        assertThat(messages).isEmpty()
    }

    @ParameterizedTest
    @ValueSource(strings = ["suspended", "suspendedFuture", "plainFuture", "defaultFuture"])
    fun `a failure fails the result and not the scope`(subCommand: String) {
        val result = executeAsync("kasync $subCommand")
        assertThat(result).isNotDone()

        pending.completeExceptionally(ShopException("closed"))

        assertThat(result.await().error).isInstanceOf(ShopException::class.java).hasMessage("closed")
        settleScope()
        assertThat(messages).containsExactly("closed")
        assertThat(printed).isEmpty()
        assertScopeSurvived()
    }

    @Test
    fun `a failure before the handler suspends`() {
        assertThat(executeAsync("kasync immediately").await().error).isInstanceOf(ShopException::class.java)

        settleScope()
        assertThat(messages).containsExactly("closed")
        assertScopeSurvived()
    }

    /** A handler with a default value is called through Kotlin's reflection, which wraps what it throws. */
    @ParameterizedTest
    @ValueSource(strings = ["plainThrow", "defaultThrow"])
    fun `the result holds what a handler has thrown`(subCommand: String) {
        assertThat(executeAsync("kasync $subCommand").await().error).isInstanceOf(ShopException::class.java).hasMessage("closed")

        assertThat(messages).containsExactly("closed")
        assertThat(printed).isEmpty()
    }

    @ParameterizedTest
    @ValueSource(strings = ["join", "await", "suspended"])
    fun `a future argument that fails is reported once`(subCommand: String) {
        imperat.registerCommand(KotlinFutureCommand())

        assertThat(executeAsync("kfuture $subCommand notanint").await().hasFailed()).isTrue()

        settleScope()
        assertThat(messages).containsExactly("Invalid integer format 'notanint'")
        assertThat(printed).isEmpty()
        assertScopeSurvived()
    }

    @ParameterizedTest
    @ValueSource(strings = ["suspendedFuture", "plainFuture", "defaultFuture"])
    fun `the synchronous API reports a returned future that fails`(subCommand: String) {
        assertThat(imperat.execute(sender, "kasync $subCommand").hasFailed()).isFalse()
        settleScope()
        assertThat(messages).isEmpty()

        pending.completeExceptionally(ShopException("closed"))

        assertThat(messages).containsExactly("closed")
        assertThat(printed).isEmpty()
        assertScopeSurvived()
    }

    @Test
    fun `a return resolver deals with the failure of a future`() {
        val result = executeAsync("kasync resolvedFuture")
        assertThat(result).isNotDone()

        pending.completeExceptionally(ShopException("closed"))

        assertThat(result.await().error).isInstanceOf(ShopException::class.java)
        assertThat(messages).containsExactly("resolved")
        assertThat(printed).isEmpty()
    }

    @Test
    fun `a scope that is cancelled while the handler is suspended`() {
        val result = executeAsync("kasync suspended")

        scope.cancel()

        assertThat(result.await().error).isInstanceOf(CancellationException::class.java)
    }

    @Test
    fun `a scope that has been cancelled before`() {
        scope.cancel()

        assertThat(executeAsync("kasync suspended").await().error).isInstanceOf(CancellationException::class.java)
    }

    /** Otherwise a scope that waits for its coroutines could never end. */
    @Test
    fun `a future that never completes does not occupy the scope`() {
        val result = executeAsync("kasync suspendedFuture")

        settleScope()

        assertThat(result).isNotDone()
    }

    @Test
    fun `a blocking handler run by the coroutine coordinator`() {
        val release = CountDownLatch(1)
        imperat.registerSimpleCommand(
            Command.create(imperat, "blocking")
                .pathway(
                    CommandPathway.builder<TestCommandSource>()
                        .coordinator(CoroutineCommandCoordinator(scope))
                        .execute { _, _ ->
                            check(release.await(10, TimeUnit.SECONDS))
                            throw ShopException("closed")
                        }
                )
                .build()
        )

        val result = executeAsync("blocking")
        assertThat(result).isNotDone()
        release.countDown()

        assertThat(result.await().error).isInstanceOf(ShopException::class.java)
        settleScope()
        assertThat(messages).containsExactly("closed")
        assertScopeSurvived()
    }
}
