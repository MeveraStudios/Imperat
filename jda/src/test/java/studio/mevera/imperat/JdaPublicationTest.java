package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

/** CON-02: local slash mappings stay coherent while, and after, Discord is updated. */
class JdaPublicationTest {

    private final PublishedMappings<String> mappings = new PublishedMappings<>();

    private void publishSuccessfully(Map<String, String> next) {
        mappings.publish(next, () -> CompletableFuture.completedFuture(null)).join();
    }

    @Test
    void theFirstPublicationIsVisibleImmediately() {
        mappings.publish(Map.of("a", "1"), CompletableFuture::new);

        assertThat(mappings.get("a")).isEqualTo("1");
    }

    @Test
    void whileDiscordIsUpdatingOldEntriesStayAndNewOnesAreAdded() {
        publishSuccessfully(Map.of("kept", "old", "removed", "old"));
        var remote = new CompletableFuture<Void>();

        mappings.publish(Map.of("kept", "new", "added", "new"), () -> remote);

        assertThat(mappings.get("kept")).isEqualTo("old");
        assertThat(mappings.get("removed")).isEqualTo("old");
        assertThat(mappings.get("added")).isEqualTo("new");

        remote.complete(null);

        assertThat(mappings.get("kept")).isEqualTo("new");
        assertThat(mappings.get("removed")).isNull();
        assertThat(mappings.get("added")).isEqualTo("new");
    }

    @Test
    void aFailedUpdateRestoresTheLastGoodMappings() {
        publishSuccessfully(Map.of("a", "old"));

        var result = mappings.publish(
                Map.of("b", "new"), () -> CompletableFuture.failedFuture(new IllegalStateException("Discord down")));

        assertThat(result).isCompletedExceptionally();
        assertThat(mappings.get("a")).isEqualTo("old");
        assertThat(mappings.get("b")).isNull();
    }

    @Test
    void anUpdateThatThrowsImmediatelyIsTreatedAsFailed() {
        publishSuccessfully(Map.of("a", "old"));

        var result = mappings.publish(Map.of("b", "new"), () -> {
            throw new IllegalStateException("not connected");
        });

        assertThat(result).isCompletedExceptionally();
        assertThat(mappings.get("b")).isNull();
    }
}
