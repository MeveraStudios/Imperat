package net.minecraft.commands.arguments;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

/** Minecraft's type for the names on a scoreboard: a word of any characters, or a target selector. */
public final class ArgumentScoreholder implements ArgumentType<String> {

    public ArgumentScoreholder(boolean multiple) {
    }

    @Override
    public String parse(StringReader reader) throws CommandSyntaxException {
        int start = reader.getCursor();
        while (reader.canRead() && reader.peek() != ' ') {
            reader.skip();
        }
        String word = reader.getString().substring(start, reader.getCursor());
        if (word.startsWith("@") && !word.matches("@[aeprs](\\[.*])?")) {
            throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownArgument().createWithContext(reader);
        }
        return word;
    }
}
