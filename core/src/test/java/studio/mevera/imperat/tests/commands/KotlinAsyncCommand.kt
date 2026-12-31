package studio.mevera.imperat.tests.commands

import kotlinx.coroutines.future.await
import studio.mevera.imperat.annotations.base.element.MethodElement
import studio.mevera.imperat.annotations.types.ExplicitReturnResolver
import studio.mevera.imperat.annotations.types.Named
import studio.mevera.imperat.annotations.types.RootCommand
import studio.mevera.imperat.annotations.types.SubCommand
import studio.mevera.imperat.command.returns.BaseReturnResolver
import studio.mevera.imperat.context.ExecutionContext
import studio.mevera.imperat.tests.TestCommandSource
import java.util.concurrent.CompletableFuture

class KotlinResolver : BaseReturnResolver<TestCommandSource, Any>(Any::class.java) {
    override fun handle(context: ExecutionContext<TestCommandSource>, method: MethodElement, value: Any?) {
        context.source().reply("resolved")
    }
}

/** Its handlers finish when [pending] does. */
@RootCommand("kasync")
class KotlinAsyncCommand(private val pending: CompletableFuture<String>) {

    @SubCommand("suspended")
    suspend fun suspended(source: TestCommandSource) {
        source.reply("result=" + pending.await())
    }

    @SubCommand("immediately")
    suspend fun immediately(source: TestCommandSource) {
        throw ShopException("closed")
    }

    @SubCommand("suspendedFuture")
    suspend fun suspendedFuture(source: TestCommandSource): CompletableFuture<String> = pending

    @SubCommand("plainFuture")
    fun plainFuture(source: TestCommandSource): CompletableFuture<String> = pending

    @SubCommand("defaultFuture")
    fun defaultFuture(source: TestCommandSource, @Named("name") name: String = "bob"): CompletableFuture<String> = pending

    @SubCommand("plainThrow")
    fun plainThrow(source: TestCommandSource): CompletableFuture<String> = throw ShopException("closed")

    @SubCommand("defaultThrow")
    fun defaultThrow(source: TestCommandSource, @Named("name") name: String = "bob"): CompletableFuture<String> = throw ShopException("closed")

    @SubCommand("resolvedFuture")
    @ExplicitReturnResolver(KotlinResolver::class)
    suspend fun resolvedFuture(source: TestCommandSource): CompletableFuture<String> = pending

    @SubCommand("text")
    suspend fun text(source: TestCommandSource): String = "text"
}
