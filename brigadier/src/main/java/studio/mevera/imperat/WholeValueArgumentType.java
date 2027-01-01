package studio.mevera.imperat;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import studio.mevera.imperat.util.StringUtils;

import java.util.function.Predicate;

/**
 * Finds the end of a value for which clients have a type of Minecraft. Such a type may read several words, and one node
 * stands for all of them.
 *
 * <p>The node takes what the client takes. It also takes a value that the client refuses, because Imperat is the one to
 * judge it. That is then as many words as Imperat may read, since an incomplete value is refused too, and must not be
 * mistaken for a complete one with something else behind it.</p>
 */
final class WholeValueArgumentType implements ArgumentType<String> {

    private final ArgumentType<?> clientType;
    private final int fewestWords;
    private final int mostWords;
    private final ArgumentType<String> firstWord;

    /** @param reserved words that this leaves to sibling nodes, such as flag names */
    WholeValueArgumentType(ArgumentType<?> clientType, int fewestWords, int mostWords, Predicate<String> reserved) {
        this.clientType = clientType;
        this.fewestWords = fewestWords;
        this.mostWords = mostWords;
        this.firstWord = new PermissiveStringArgumentType(reserved);
    }

    @Override
    public String parse(StringReader reader) throws CommandSyntaxException {
        int start = reader.getCursor();
        firstWord.parse(reader);
        reader.setCursor(start);

        int end = readLikeClient(reader)
                          ? Math.max(reader.getCursor(), endOfWords(reader.getString(), start, fewestWords))
                          : endOfWords(reader.getString(), start, mostWords);
        reader.setCursor(end);
        return reader.getString().substring(start, end);
    }

    private boolean readLikeClient(StringReader reader) {
        try {
            clientType.parse(reader);
            return !reader.canRead() || reader.peek() == ' ';
        } catch (CommandSyntaxException refused) {
            return false;
        }
    }

    /** The end of the line if it has less words. */
    private static int endOfWords(String line, int start, int words) {
        int end = start;
        for (int word = 0; word < words; word++) {
            while (end < line.length() && Character.isWhitespace(line.charAt(end))) {
                end++;
            }
            if (end == line.length()) {
                return end;
            }
            end = StringUtils.endOfToken(line, end);
        }
        return end;
    }

    /** Whether the other type takes the same input, apart from the words that are left to other nodes. */
    @Override
    public boolean equals(Object other) {
        return other instanceof WholeValueArgumentType type
                       && clientType.equals(type.clientType)
                       && fewestWords == type.fewestWords
                       && mostWords == type.mostWords;
    }

    @Override
    public int hashCode() {
        return clientType.hashCode();
    }
}
