package studio.mevera.imperat.bukkit.test;

import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.stream.Stream;

/**
 * What Paper does when a player presses tab: {@code ServerGamePacketListenerImpl#handleCustomCommandSuggestions}
 * fires {@link AsyncTabCompleteEvent} on a thread of its own, and only asks the command on the main thread if nobody
 * has handled the event.
 */
final class PaperTabCompletion implements AutoCloseable {

    private static final ThreadFactory THREADS = task -> {
        Thread thread = new Thread(task, "Async Tab Complete Thread");
        thread.setDaemon(true);
        return thread;
    };

    private final ServerMock server;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(THREADS);

    PaperTabCompletion(ServerMock server) {
        this.server = server;
    }

    static long listenersOf(Plugin plugin) {
        return Stream.of(AsyncTabCompleteEvent.getHandlerList().getRegisteredListeners())
                       .filter(listener -> listener.getPlugin() == plugin)
                       .count();
    }

    /** The future only completes once every listener has returned, which fails if one of them throws. */
    CompletableFuture<AsyncTabCompleteEvent> fire(CommandSender sender, String line, boolean isCommand) {
        return fire(new AsyncTabCompleteEvent(sender, line, isCommand, null));
    }

    CompletableFuture<AsyncTabCompleteEvent> fire(AsyncTabCompleteEvent event) {
        return CompletableFuture.supplyAsync(() -> {
            server.getPluginManager().callEvent(event);
            return event;
        }, executor);
    }

    /** What the client is sent. Called on the main thread. */
    List<String> request(CommandSender sender, String line) {
        AsyncTabCompleteEvent event = fire(sender, line, true).join();
        if (event.isHandled() || event.isCancelled()) {
            return event.isCancelled() ? List.of() : List.copyOf(event.getCompletions());
        }
        return onMainThread(sender, line);
    }

    List<String> onMainThread(CommandSender sender, String line) {
        List<String> completions = server.getCommandMap().tabComplete(sender, line.startsWith("/") ? line.substring(1) : line);
        return completions == null ? List.of() : completions;
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
