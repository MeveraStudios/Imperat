package studio.mevera.imperat.responses;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.placeholders.Placeholder;
import studio.mevera.imperat.placeholders.PlaceholderDataProvider;
import studio.mevera.imperat.util.ImperatDebugger;
import studio.mevera.imperat.util.Preconditions;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public class Response {

    private final ResponseKey key;
    /** Computes the text from the context, {@code null} if {@link #contentSupplier} is the text. */
    private final @Nullable Function<CommandContext<?>, String> contextualContent;
    private final ResponseContentFetcher contentFetcher;
    private final Set<String> possiblePlaceholders = new HashSet<>();
    /** The default text. A contextual response takes it over from the response it replaces, if there is one. */
    private @Nullable Supplier<String> contentSupplier;
    private Tone tone = Tone.REPLY;

    protected Response(
            ResponseKey key,
            Supplier<String> contentSupplier,
            @Nullable ResponseContentFetcher contentFetcher
    ) {
        this(key, contentSupplier, null, contentFetcher);
    }

    protected Response(
            ResponseKey key,
            Supplier<String> contentSupplier
    ) {
        this(key, contentSupplier, null, null);
    }

    private Response(
            ResponseKey key,
            @Nullable Supplier<String> contentSupplier,
            @Nullable Function<CommandContext<?>, String> contextualContent,
            @Nullable ResponseContentFetcher contentFetcher
    ) {
        this.key = key;
        this.contentSupplier = contentSupplier;
        this.contextualContent = contextualContent;
        this.contentFetcher = contentFetcher;
    }

    @SuppressWarnings("unchecked")
    static <S extends CommandSource> Response contextual(
            ResponseKey key,
            Function<? super CommandContext<S>, String> content,
            @Nullable ResponseContentFetcher contentFetcher
    ) {
        Preconditions.notNull(content, "content");
        return new Response(key, null, (Function<CommandContext<?>, String>) (Function<?, String>) content, contentFetcher);
    }

    public final @NotNull ResponseKey getKey() {
        return key;
    }

    public @Nullable ResponseContentFetcher getContentFetcher() {
        return contentFetcher;
    }

    public Response addPlaceholder(String id) {
        possiblePlaceholders.add(id);
        return this;
    }

    /**
     * Sends the text with {@link CommandSource#error} instead of {@link CommandSource#reply}. This also holds for a
     * response that is registered for the same key later.
     *
     * @return this response
     * @since 4.5.0
     */
    public Response markAsError() {
        tone = Tone.ERROR;
        return this;
    }

    /**
     * Sends the text with {@link CommandSource#warn} instead of {@link CommandSource#reply}. This also holds for a
     * response that is registered for the same key later, unless that one is {@linkplain #markAsError() an error}.
     *
     * @return this response
     * @since 4.5.0
     */
    public Response markAsWarning() {
        tone = Tone.WARNING;
        return this;
    }

    /** Whoever sends the key goes on doing it the same way, so only the text changes. */
    void inheritFrom(Response replaced) {
        possiblePlaceholders.addAll(replaced.possiblePlaceholders);
        if (tone == Tone.REPLY) {
            tone = replaced.tone;
        }
        if (contextualContent != null) {
            contentSupplier = replaced.contentSupplier;
        }
    }

    public Response addContextPlaceholders() {
        return addPlaceholder("command")
                       .addPlaceholder("arguments")
                       .addPlaceholder("source");
    }

    public <S extends CommandSource> CompletableFuture<Void> sendContent(CommandContext<S> ctx, @Nullable PlaceholderDataProvider placeholders) {
        var src = ctx.source();
        return getContent(ctx, placeholders)
                .thenAccept((content) -> {
                    if (content == null) {
                        throw noText();
                    }
                    switch (tone) {
                        case REPLY -> src.reply(content);
                        case WARNING -> src.warn(content);
                        case ERROR -> src.error(content);
                    }
                });
    }

    /**
     * Computes the text that {@link #sendContent} sends, for a caller that needs it at once, such as a
     * {@link studio.mevera.imperat.command.tree.help.renderers.HelpRenderer}. This happens on the calling thread,
     * without the {@link ResponseContentFetcher}.
     *
     * @param ctx          the context of the command, whose source receives the text
     * @param placeholders the values for the text, {@code null} to leave it as it is
     * @return the text
     * @throws IllegalStateException if there is no text, or a placeholder that this response does not know
     * @since 4.5.0
     */
    public <S extends CommandSource> @NotNull String getText(
            @NotNull CommandContext<S> ctx,
            @Nullable PlaceholderDataProvider placeholders
    ) {
        String content = contentFor(ctx).get();
        if (content == null) {
            throw noText();
        }
        return applyPlaceholders(content, placeholders);
    }

    private IllegalStateException noText() {
        return new IllegalStateException("The response '" + key.getKey() + "' has no text");
    }

    private <S extends CommandSource> CompletableFuture<String> getContent(CommandContext<S> ctx, @Nullable PlaceholderDataProvider placeholders) {
        var cfg = ctx.imperatConfig();
        ResponseRegistry responseRegistry = cfg.getResponseRegistry();

        ResponseContentFetcher contentFetcher = this.contentFetcher != null
                                                        ? this.contentFetcher
                                                        : responseRegistry.loadDefaultContentFetcher();

        return contentFetcher.fetch(contentFor(ctx))
                       .thenApply(content -> applyPlaceholders(content, placeholders))
                       .exceptionally((ex) -> {
                           ImperatDebugger.error("Failed to fetch content for response '" + key.getKey() + "', caused by: " + ex.getMessage());
                           throw new IllegalStateException("Failed to fetch content for response '" + key.getKey() + "'", causeOf(ex));
                       });
    }

    /** What went wrong in a future, without the exception that Java wraps around it. */
    static Throwable causeOf(Throwable failure) {
        return failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
    }

    /** Without anything that depends on the context this is always the same supplier, so a fetcher can recognize it. */
    private <S extends CommandSource> Supplier<String> contentFor(CommandContext<S> ctx) {
        ResponseContentResolver<S> resolver = ctx.imperatConfig().getResponseContentResolver();
        if (resolver == null && contextualContent == null) {
            return contentSupplier;
        }
        return () -> {
            String registered = registeredContent(ctx);
            return resolver == null || registered == null ? registered : resolvedContent(resolver, ctx, registered);
        };
    }

    private @Nullable String registeredContent(CommandContext<?> ctx) {
        if (contextualContent != null) {
            try {
                String content = contextualContent.apply(ctx);
                if (content != null) {
                    return content;
                }
            } catch (Throwable thrown) {
                var failure = new IllegalStateException(
                        "The function that is registered for the response '" + key.getKey() + "' failed", thrown);
                if (contentSupplier == null) {
                    throw failure;
                }
                ctx.imperatConfig().getThrowablePrinter().print(failure);
            }
        }
        return contentSupplier == null ? null : contentSupplier.get();
    }

    private <S extends CommandSource> String resolvedContent(
            ResponseContentResolver<S> resolver,
            CommandContext<S> ctx,
            String registered
    ) {
        try {
            String content = resolver.resolve(key, ctx, registered);
            return content == null ? registered : content;
        } catch (Throwable thrown) {
            ctx.imperatConfig().getThrowablePrinter().print(new IllegalStateException(
                    "The response content resolver failed for the response '" + key.getKey() + "'", thrown));
            return registered;
        }
    }

    private String applyPlaceholders(
            String content,
            @Nullable PlaceholderDataProvider placeholders
    ) {
        if (placeholders == null) {
            return content;
        }

        //we need to check if the possible placeholders are present in the data provider's registry.
        Set<Placeholder> unknownPlaceholders = placeholders.registry().getAll().stream()
                                                       .filter((placeholder) -> !possiblePlaceholders.contains(placeholder.id()))
                                                       .collect(Collectors.toSet());

        if (!unknownPlaceholders.isEmpty()) {
            throw new IllegalStateException("The response '" + key.getKey() + "' was provided with unknown placeholders: " +
                                                    unknownPlaceholders.stream().map(Placeholder::id).collect(Collectors.joining(", ")));
        }

        return placeholders.registry().applyPlaceholders(content);
    }

    private enum Tone {
        REPLY, WARNING, ERROR
    }

}
