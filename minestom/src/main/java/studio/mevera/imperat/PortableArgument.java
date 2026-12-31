package studio.mevera.imperat;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.minestom.server.color.Color;
import net.minestom.server.command.ArgumentParserType;
import net.minestom.server.command.CommandSender;
import net.minestom.server.command.builder.arguments.Argument;
import net.minestom.server.command.builder.exception.ArgumentSyntaxException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * The arguments that Minestom renamed, removed or gave another result between the versions this module runs on.
 * Their text is read here, only the parser that is announced to the client comes from Minestom:
 * <ul>
 *   <li>{@code ArgumentType.Color} yielded a {@link Style}. In 26.2 {@code TeamColor}, which yields an enum of its
 *       own, took its place.</li>
 *   <li>{@code ArgumentType.ResourceLocation} yielded a {@link String} up to 1.21.8 and a {@link Key} afterwards.
 *       In 2026.12.05a it was renamed to {@code Key}.</li>
 * </ul>
 */
final class PortableArgument<T> extends Argument<T> {

    private static final int INVALID_INPUT = 1;
    private static final Pattern HEX_COLOR = Pattern.compile("#?(\\p{XDigit}{3}|\\p{XDigit}{6})");

    private final ArgumentParserType clientParser;
    private final String errorMessage;
    private final Function<String, @Nullable T> reader;

    private PortableArgument(
            String id, ArgumentParserType clientParser, String errorMessage, Function<String, @Nullable T> reader
    ) {
        super(id);
        this.clientParser = clientParser;
        this.errorMessage = errorMessage;
        this.reader = reader;
    }

    static Argument<Key> key(String id) {
        return new PortableArgument<>(id, ArgumentParserType.RESOURCE_LOCATION, "Invalid resource location",
                input -> Key.parseable(input) ? Key.key(input) : null);
    }

    static Argument<NamedTextColor> namedColor(String id) {
        return colorArgument(id, PortableArgument::readName);
    }

    /** A color name, or {@code reset} for a style without a color. */
    static Argument<Style> style(String id) {
        return colorArgument(id, input -> {
            NamedTextColor color = readName(input);
            if (color != null) {
                return Style.style(color);
            }
            return input.equalsIgnoreCase("reset") ? Style.empty() : null;
        });
    }

    /** A color name, or the hexadecimal digits of any other color. */
    static Argument<TextColor> textColor(String id) {
        return colorArgument(id, PortableArgument::readNameOrHex);
    }

    /** Reads the same text as {@link #textColor(String)}. */
    static Argument<Color> color(String id) {
        return textColor(id).map(color -> new Color(color));
    }

    private static <T> Argument<T> colorArgument(String id, Function<String, @Nullable T> reader) {
        return new PortableArgument<>(id, colorNameParser(), "Undefined color", reader);
    }

    private static @Nullable NamedTextColor readName(String input) {
        return NamedTextColor.NAMES.value(input.toLowerCase(Locale.ROOT));
    }

    private static @Nullable TextColor readNameOrHex(String input) {
        if (HEX_COLOR.matcher(input).matches()) {
            return TextColor.fromCSSHexString(input.startsWith("#") ? input : "#" + input);
        }
        return readName(input);
    }

    /** The client's parser for color names is called {@code COLOR} up to 26.1 and {@code TEAM_COLOR} since 26.2. */
    private static ArgumentParserType colorNameParser() {
        for (ArgumentParserType type : ArgumentParserType.values()) {
            if (type.name().equals("COLOR") || type.name().equals("TEAM_COLOR")) {
                return type;
            }
        }
        throw new NoSuchFieldError(ArgumentParserType.class.getName() + ".TEAM_COLOR");
    }

    @Override
    public @NotNull T parse(@NotNull CommandSender sender, @NotNull String input) throws ArgumentSyntaxException {
        T value = reader.apply(input);
        if (value == null) {
            throw new ArgumentSyntaxException(errorMessage, input, INVALID_INPUT);
        }
        return value;
    }

    @Override
    public @NotNull ArgumentParserType parser() {
        return clientParser;
    }
}
