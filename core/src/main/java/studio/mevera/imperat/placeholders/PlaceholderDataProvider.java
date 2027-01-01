package studio.mevera.imperat.placeholders;

import org.jetbrains.annotations.NotNull;

import java.util.Optional;

public interface PlaceholderDataProvider {

    static PlaceholderDataProvider createDefault() {
        return new DefaultPlaceholderDataProvider();
    }

    PlaceholderRegistry registry();

    default void register(String id, Placeholder placeholder) {
        registry().setData(id, placeholder);
    }

    /**
     * Registers the value of a placeholder.
     *
     * @param id    the name of the placeholder, without {@code %}
     * @param value the text that takes its place
     * @return this provider
     * @since 4.5.0
     */
    default PlaceholderDataProvider with(@NotNull String id, @NotNull String value) {
        register(id, Placeholder.builder(id).resolver(ignored -> value).build());
        return this;
    }

    default Optional<Placeholder> get(String id) {
        return registry().getData(id);
    }


}
