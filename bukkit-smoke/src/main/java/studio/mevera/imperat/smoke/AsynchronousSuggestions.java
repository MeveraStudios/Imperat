package studio.mevera.imperat.smoke;

import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Fires the event with which Paper asks for the completions of a player, on another thread than the main one. Nobody
 * is online during the self test, so the player is a stand-in that only has permissions.
 */
final class AsynchronousSuggestions {

    private AsynchronousSuggestions() {
    }

    /** What the listeners suggest to the player, or {@code null} if they leave {@code line} to the main thread. */
    static @Nullable List<String> of(@NotNull String line) throws Exception {
        AsyncTabCompleteEvent event = new AsyncTabCompleteEvent(permittedPlayer(), line, true, null);
        // The main thread waits here, so this also fails if a listener needs it.
        CompletableFuture.runAsync(event::callEvent).get(10, TimeUnit.SECONDS);
        return event.isHandled() ? List.copyOf(event.getCompletions()) : null;
    }

    private static Player permittedPlayer() {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class}, (proxy, method, args) ->
                switch (method.getName()) {
                    case "hasPermission", "isOp" -> true;
                    case "getName", "toString" -> "SmokeTest";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
