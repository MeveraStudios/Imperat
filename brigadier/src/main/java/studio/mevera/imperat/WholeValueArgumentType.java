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
 * judge it. That is then as many words as the argument declares, since an incomplete value is refused too, and must not be
 * mistaken for a complete one with something else behind it.</p>
 */
final class WholeValueArgumentType implements ArgumentType<String> {

    private final ArgumentType<?> clientType;
    private final int words;
    private final ArgumentType<String> firstWord;

    /**
     * @param words    how many words a value has, at least
     * @param reserved words that this leaves to sibling nodes, such as flag names
     */
    WholeValueArgumentType(ArgumentType<?> clientType, int words, Predicate<String> reserved) {
        this.clientType = clientType;
        this.words = words;
        this.firstWord = new PermissiveStringArgumentType(reserved);
    }

    @Override
    public String parse(StringReader reader) throws CommandSyntaxException {
        int start = reader.getCursor();
        firstWord.parse(reader);
        reader.setCursor(start);

        int endOfWords = endOfWords(reader.getString(), start, words);
        int end = readLikeClient(reader) ? Math.max(reader.getCursor(), endOfWords) : endOfWords;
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
                       && words == type.words;
    }

    @Override
    public int hashCode() {
        return clientType.hashCode();
    }
}
