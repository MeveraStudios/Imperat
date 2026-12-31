package studio.mevera.imperat.smoke;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.providers.SuggestionProvider;

import java.util.List;

public final class ColorSuggestions implements SuggestionProvider<BukkitCommandSource> {

    @Override
    public List<String> provide(SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument) {
        return List.of("red", "green", "blue");
    }
}
