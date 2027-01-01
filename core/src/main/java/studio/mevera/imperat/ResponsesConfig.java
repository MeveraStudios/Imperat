package studio.mevera.imperat;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.responses.Response;
import studio.mevera.imperat.responses.ResponseContentResolver;
import studio.mevera.imperat.responses.ResponseKey;

import java.util.function.Function;
import java.util.function.Supplier;

public final class ResponsesConfig<S extends CommandSource> {

    private final ImperatConfig<S> config;

    ResponsesConfig(ImperatConfig<S> config) {
        this.config = config;
    }

    public ResponsesConfig<S> register(Response response) {
        config.getResponseRegistry().registerResponse(response);
        return this;
    }

    public ResponsesConfig<S> register(ResponseKey key, Supplier<String> contentSupplier, String... placeholders) {
        config.getResponseRegistry().registerResponse(key, contentSupplier, placeholders);
        return this;
    }

    /**
     * Registers a text that depends on who receives it.
     *
     * @see ConfigBuilder#contextualResponse(ResponseKey, Function, String...)
     * @since 4.5.0
     */
    public ResponsesConfig<S> registerContextual(
            @NotNull ResponseKey key,
            @NotNull Function<? super CommandContext<S>, @Nullable String> content,
            String... placeholders
    ) {
        config.getResponseRegistry().registerContextualResponse(key, content, placeholders);
        return this;
    }

    /**
     * Sets what decides the text of every response.
     *
     * @see ConfigBuilder#responseContentResolver(ResponseContentResolver)
     * @since 4.5.0
     */
    public ResponsesConfig<S> contentResolver(@NotNull ResponseContentResolver<S> resolver) {
        config.setResponseContentResolver(resolver);
        return this;
    }
}
