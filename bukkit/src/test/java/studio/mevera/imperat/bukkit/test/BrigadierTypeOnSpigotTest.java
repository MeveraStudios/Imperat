package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.event.server.ServerLoadEvent.LoadType;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitConfigBuilder;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Suggest;

import java.util.ArrayList;
import java.util.List;

/** Spigot's clients only get text arguments, so a type from {@code brigadierType} is not used there. */
class BrigadierTypeOnSpigotTest extends SpigotServerTest {

    private final List<String> typesCreatedFor = new ArrayList<>();

    @RootCommand("volume")
    public static final class VolumeCommand {

        @Execute
        public void run(BukkitCommandSource source, @Named("percent") @Suggest({"25", "50"}) int percent) {
            source.reply("volume " + percent);
        }
    }

    @Override
    protected BukkitImperat<BukkitCommandSource> createImperat(BukkitConfigBuilder<BukkitCommandSource> builder) {
        return builder.brigadierType(int.class, argument -> {
            typesCreatedFor.add(argument.getName());
            return IntegerArgumentType.integer(0, 100);
        }).build();
    }

    @Test
    void theClientKeepsItsTextArgument() {
        imperat.registerCommand(new VolumeCommand());
        var steve = server.join("Steve");
        server.enableCommands();
        server.getPluginManager().callEvent(new ServerLoadEvent(LoadType.STARTUP));

        assertTrue(steve.accepts("volume 50"));
        assertTrue(steve.accepts("volume 500"));
        assertEquals(List.of("25", "50"), steve.completionsOf("volume "));
        assertEquals(List.of(), typesCreatedFor);
    }
}
