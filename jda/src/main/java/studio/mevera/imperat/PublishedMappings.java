package studio.mevera.imperat;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * The local name-to-mapping table that mirrors what Discord knows, swapped as immutable snapshots.
 *
 * <p>While an update is in flight, existing names keep their last confirmed mapping and new names
 * are added. The new table replaces it only once Discord confirms; a failed update restores the
 * last confirmed one. Until a first update succeeds, the newest table is served as a best effort.</p>
 *
 * <p>Reads are safe from any thread. Calls to {@link #publish} must not overlap.</p>
 */
final class PublishedMappings<M> {

    private volatile Map<String, M> active = Map.of();
    private boolean confirmed;

    @Nullable M get(@NotNull String name) {
        return active.get(name);
    }

    @NotNull CompletableFuture<Void> publish(
            @NotNull Map<String, M> next,
            @NotNull Supplier<? extends CompletableFuture<?>> remoteUpdate
    ) {
        Map<String, M> lastGood = active;
        Map<String, M> target = Map.copyOf(next);
        if (confirmed) {
            Map<String, M> transition = new HashMap<>(target);
            transition.putAll(lastGood);
            active = Map.copyOf(transition);
        } else {
            active = target;
        }

        CompletableFuture<?> remote;
        try {
            remote = remoteUpdate.get();
        } catch (RuntimeException e) {
            remote = CompletableFuture.failedFuture(e);
        }
        return remote.handle((ignored, error) -> {
            if (error == null) {
                active = target;
                confirmed = true;
                return CompletableFuture.<Void>completedFuture(null);
            }
            if (confirmed) {
                active = lastGood;
            }
            return CompletableFuture.<Void>failedFuture(error);
        }).thenCompose(outcome -> outcome);
    }
}
