package studio.mevera.imperat.tests.commands

import kotlinx.coroutines.future.await
import kotlinx.coroutines.yield
import studio.mevera.imperat.annotations.types.Named
import studio.mevera.imperat.annotations.types.RootCommand
import studio.mevera.imperat.annotations.types.SubCommand
import studio.mevera.imperat.exception.CommandException
import studio.mevera.imperat.tests.TestCommandSource
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class Shop

class ShopException(message: String) : CommandException(message)

@RootCommand("kfuture")
class KotlinFutureCommand {

    @SubCommand("join")
    fun join(src: TestCommandSource, @Named("number") number: CompletableFuture<Int>) {
        src.reply("number=" + number.join())
    }

    @SubCommand("await")
    suspend fun await(src: TestCommandSource, @Named("number") number: CompletableFuture<Int>) {
        src.reply("number=" + number.await())
    }

    @SubCommand("suspended")
    suspend fun suspended(src: TestCommandSource, @Named("number") number: CompletableFuture<Int>) {
        val late = CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS)
        src.reply("number=" + number.handleAsync({ _, _ -> number }, late).thenCompose { it }.await())
    }

    @SubCommand("shop")
    suspend fun shop(src: TestCommandSource, @Named("shop") shop: CompletableFuture<Shop>) {
        val late = CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS)
        shop.handleAsync({ _, _ -> shop }, late).thenCompose { it }.await()
    }

    @SubCommand("fail")
    suspend fun fail(src: TestCommandSource, @Named("number") number: CompletableFuture<Int>) {
        throw IllegalStateException("bug in the handler")
    }

    @SubCommand("failLater")
    suspend fun failLater(src: TestCommandSource, @Named("number") number: CompletableFuture<Int>) {
        yield()
        throw IllegalStateException("bug in the handler")
    }
}
