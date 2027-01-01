package io.papermc.paper.command.brigadier.argument;

import com.mojang.brigadier.LiteralMessage;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStackSuggestionContext;
import net.minecraft.commands.CommandBox;
import org.bukkit.command.CommandSender;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.CompletableFuture;

/** One of the types that need a context to parse and to suggest, like those for items on Minecraft 26.4. */
public final class ContextualArgumentType implements ArgumentType<ContextualArgumentType.Gem> {

    /** @param owner the sender in the context it was parsed with */
    public record Gem(String name, CommandSender owner) {
    }

    private static final String NAME = "emerald";

    @Override
    public Gem parse(StringReader reader) throws CommandSyntaxException {
        CommandSender owner = CommandBox.grabParseContext().legacyCommandSourceStack().getSender();
        String name = reader.readUnquotedString();
        if (!name.equals(NAME)) {
            throw new SimpleCommandExceptionType(new LiteralMessage("no gem " + name)).createWithContext(reader);
        }
        return new Gem(name, owner);
    }

    @Override
    public <S> @NotNull CompletableFuture<Suggestions> listSuggestions(
            @NotNull CommandContext<S> context, @NotNull SuggestionsBuilder builder
    ) {
        if (!(context.getSource() instanceof CommandSourceStackSuggestionContext source)) {
            throw new UnsupportedOperationException("Invalid context: " + context.getSource());
        }
        return builder.suggest(NAME).suggest("of-" + source.sender().getName()).buildFuture();
    }
}
