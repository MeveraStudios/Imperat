package studio.mevera.imperat.util;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.QuoteStyle;
import studio.mevera.imperat.context.TypedToken;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class StringUtils {

    public final static char DOUBLE_QUOTE = '"', SINGLE_QUOTE = '\'';

    /**
     * Pattern to extract snowflake IDs. Useful for JDA
     */
    public static final Pattern SNOWFLAKE = Pattern.compile("<(@!|@|@&|#)(?<snowflake>\\d{18})>");

    /**
     * General utilities for string operations
     */
    private StringUtils() {
    }

    public static @Nullable String getSnowflake(String mention) {
        Matcher matcher = SNOWFLAKE.matcher(mention);
        if (matcher.find()) {
            return matcher.group(2);
        }
        return null;
    }

    public static @NotNull String stripNamespace(@NotNull String command) {
        int colon = command.indexOf(':');
        if (colon == -1) {
            return command;
        }
        return command.substring(colon + 1);
    }

    public static String normalizedParameterFormatting(String parameterContent, boolean optional) {
        String prefix, suffix;
        if (optional) {
            prefix = "[";
            suffix = "]";
        } else {
            prefix = "<";
            suffix = ">";
        }
        return prefix + parameterContent + suffix;
    }

    public static ArgumentInput parseToQueue(String argumentsInOneLine, boolean autoCompletion, boolean extraSpace) {
        // "add "
        if (argumentsInOneLine.isEmpty()) {
            return !autoCompletion ? ArgumentInput.of(argumentsInOneLine) : ArgumentInput.parse(" ");
        }

        List<TypedToken> toCollect = new ArrayList<>();
        char[] chars = argumentsInOneLine.toCharArray();
        StringBuilder builder = new StringBuilder();

        for (int i = 0; i < chars.length; i++) {
            char c = chars[i];

            if (isQuoteChar(c) && i != chars.length - 1 && (builder.isEmpty() || isInlineFlagHead(builder))) {
                // Quoted span: scan ahead for the matching end quote, honouring
                // backslash escapes (\" → literal ", \\ → literal \). A quote
                // opens a span at the start of a token, or right behind the `=` of
                // a flag (--name="a b"). Other mid-token quotes (e.g. foo"bar") are
                // kept as literal chars so identifier-like inputs are not split
                // unexpectedly.
                int endQuoteIndex = findClosingQuote(argumentsInOneLine, i + 1, c);

                // Quotes behind a `=` count only if they surround the whole value.
                if (endQuoteIndex != -1 && (builder.isEmpty() || endsWord(argumentsInOneLine, endQuoteIndex))) {
                    int tokenStart = i - builder.length();
                    int j = i + 1;
                    while (j < endQuoteIndex) {
                        char ch = chars[j];
                        if (ch == '\\' && j + 1 < endQuoteIndex) {
                            char next = chars[j + 1];
                            if (next == c || next == '\\') {
                                builder.append(next);
                                j += 2;
                                continue;
                            }
                        }
                        builder.append(ch);
                        j++;
                    }
                    QuoteStyle style = c == SINGLE_QUOTE ? QuoteStyle.SINGLE : QuoteStyle.DOUBLE;
                    toCollect.add(new TypedToken(builder.toString(), tokenStart, endQuoteIndex + 1, style));
                    i = endQuoteIndex;
                    builder = new StringBuilder();
                    continue;
                }
                // If no matching end quote, fall through to treat as regular character
            }

            if (Character.isWhitespace(c)) {

                if (!builder.isEmpty()) {
                    toCollect.add(new TypedToken(builder.toString(), i - builder.length(), i));
                    if (autoCompletion && i == chars.length - 1) {
                        toCollect.add(new TypedToken(String.valueOf(c), i, i + 1));
                    }
                    builder = new StringBuilder();
                }

                continue;
            }

            builder.append(c);
        }

        // Don't forget to add any remaining content
        if (!builder.isEmpty()) {
            toCollect.add(new TypedToken(builder.toString(), chars.length - builder.length(), chars.length));
        }

        if (autoCompletion && extraSpace) {
            toCollect.add(new TypedToken(" ", chars.length, chars.length));
        }

        return ArgumentInput.of(argumentsInOneLine, toCollect);
    }

    /**
     * Returns the index of the matching closing quote for the opener at
     * {@code searchFrom - 1}, or {@code -1} if none exists. Treats
     * {@code \"} and {@code \\} as escaped literals so the closing scan
     * does not stop on an escaped quote.
     */
    private static int findClosingQuote(String line, int searchFrom, char opener) {
        for (int j = searchFrom; j < line.length(); j++) {
            char ch = line.charAt(j);
            if (ch == '\\' && j + 1 < line.length()) {
                char next = line.charAt(j + 1);
                if (next == opener || next == '\\') {
                    j++; // skip escaped char
                    continue;
                }
            }
            if (isEndOfQuote(opener, ch)) {
                return j;
            }
        }
        return -1;
    }

    /** Whether {@code head} is a flag and its {@code =}, so that the value of the flag comes next. */
    private static boolean isInlineFlagHead(CharSequence head) {
        String text = head.toString();
        return !text.isEmpty() && text.indexOf('=') == text.length() - 1 && Patterns.isInputFlag(text);
    }

    private static boolean endsWord(String line, int index) {
        return index + 1 == line.length() || Character.isWhitespace(line.charAt(index + 1));
    }

    public static ArgumentInput parseToQueue(String argumentsInOneLine, boolean autoCompletion) {
        return parseToQueue(argumentsInOneLine, autoCompletion, false);
    }

    /**
     * Where a token ends when {@code line} is split like {@link #parseToQueue(String, boolean)} splits it. A quoted
     * span ends with its closing quote, even without whitespace behind that. The quoted value of a flag, as in
     * {@code --name="a b"}, is a part of the token of the flag.
     *
     * @param line the line the token is in
     * @param start the index of its first character, which is not whitespace
     * @return the index behind its last character
     * @since 4.5.0
     */
    public static int endOfToken(@NotNull String line, int start) {
        char first = line.charAt(start);
        int closingQuote = isQuoteChar(first) ? findClosingQuote(line, start + 1, first) : -1;
        if (closingQuote != -1) {
            return closingQuote + 1;
        }
        int end = start + 1;
        while (end < line.length() && !Character.isWhitespace(line.charAt(end))) {
            char ch = line.charAt(end);
            if (isQuoteChar(ch) && isInlineFlagHead(line.substring(start, end))) {
                int closing = findClosingQuote(line, end + 1, ch);
                if (closing != -1 && endsWord(line, closing)) {
                    return closing + 1;
                }
            }
            end++;
        }
        return end;
    }


    public static boolean isQuoteChar(char ch) {
        return ch == DOUBLE_QUOTE || ch == SINGLE_QUOTE;
    }

    public static boolean isEndOfQuote(char quoteStarter, char value) {
        return isQuoteChar(value) && isQuoteChar(quoteStarter) && quoteStarter == value;
    }
}

