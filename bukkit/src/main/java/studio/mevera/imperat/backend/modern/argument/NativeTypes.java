package studio.mevera.imperat.backend.modern.argument;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import io.papermc.paper.command.brigadier.argument.CustomArgumentType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.BukkitCommandSource;

import java.util.concurrent.CompletableFuture;

/**
 * Uses the types of Paper's {@code ArgumentTypes} outside Minecraft's own parsing of a command. Up to Minecraft 26.3
 * they only need what they are given. Since 26.4 some of them, like the one for items, also need what
 * {@link MinecraftContexts} provides.
 *
 * @since 4.5.0
 */
public final class NativeTypes {

    private NativeTypes() {
    }

    static <N> N parse(
            @NotNull ArgumentType<N> type,
            @NotNull StringReader reader,
            @NotNull BukkitCommandSource source
    ) throws CommandSyntaxException {
        MinecraftContexts contexts = MinecraftContexts.ofThisServer();
        Object stack = contexts == null ? null : contexts.stackOf(source);
        if (stack == null) {
            return type.parse(reader);
        }
        var parsing = new Parsing<>(type, reader);
        contexts.runWithParseContext(stack, parsing);
        return parsing.result();
    }

    /**
     * What {@code type} suggests to the source of {@code context}. A {@link CustomArgumentType} comes from a plugin, and
     * gets the source that Paper's API promises.
     */
    public static <S> @NotNull CompletableFuture<Suggestions> suggest(
            @NotNull ArgumentType<?> type,
            @NotNull CommandContext<S> context,
            @NotNull SuggestionsBuilder builder
    ) {
        MinecraftContexts contexts = MinecraftContexts.ofThisServer();
        if (contexts == null || type instanceof CustomArgumentType<?, ?> || !contexts.isStack(context.getSource())) {
            return type.listSuggestions(context, builder);
        }
        return type.listSuggestions(withSource(context, contexts.suggestionContext(context.getSource())), builder);
    }

    /** The argument types of Minecraft look at the class of the source themselves. */
    @SuppressWarnings("unchecked")
    private static CommandContext<Object> withSource(CommandContext<?> context, Object source) {
        return ((CommandContext<Object>) context).copyFor(source);
    }

    /** Takes the result out of a {@link Runnable}, including the exception that refuses the input. */
    private static final class Parsing<N> implements Runnable {

        private final ArgumentType<N> type;
        private final StringReader reader;
        private @Nullable N value;
        private @Nullable CommandSyntaxException refusal;

        private Parsing(ArgumentType<N> type, StringReader reader) {
            this.type = type;
            this.reader = reader;
        }

        @Override
        public void run() {
            try {
                value = type.parse(reader);
            } catch (CommandSyntaxException e) {
                refusal = e;
            }
        }

        private N result() throws CommandSyntaxException {
            if (refusal != null) {
                throw refusal;
            }
            return value;
        }
    }
}
