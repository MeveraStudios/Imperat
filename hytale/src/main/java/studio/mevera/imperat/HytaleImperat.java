package studio.mevera.imperat;

import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.console.ConsoleSender;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.providers.CommandSourceMapper;

public class HytaleImperat<S extends HytaleCommandSource> extends BaseImperat<S> {

    protected final JavaPlugin plugin;

    HytaleImperat(JavaPlugin plugin, @NotNull ImperatConfig<S> config) {
        super(config);
        this.plugin = plugin;
    }

    public static HytaleConfigBuilder<HytaleCommandSource> builder(JavaPlugin plugin) {
        return new HytaleConfigBuilder<>(plugin, HytaleCommandSource.class, CommandSourceMapper.identity());
    }

    public static <S extends HytaleCommandSource> HytaleConfigBuilder<S> builder(
            JavaPlugin plugin, Class<S> sourceClass, CommandSourceMapper<HytaleCommandSource, S> mapper
    ) {
        return new HytaleConfigBuilder<>(plugin, sourceClass, mapper);
    }

    @Override
    public JavaPlugin getPlatform() {
        return plugin;
    }

    @Override
    public void shutdownPlatform() {
        HytaleServer.get().getPluginManager()
                .unload(plugin.getIdentifier());
    }

    @Override
    protected void publishToPlatform(@NotNull Command<S> command) {
        registerHytaleCommand(
                new InternalHytaleCommand<>(this, command)
        );
    }

    void registerHytaleCommand(InternalHytaleCommand<S> hytaleCommand) {
        plugin.getCommandRegistry().registerCommand(hytaleCommand);
    }

    @Override
    protected void retractFromPlatform(@NotNull Command<S> command) {
        var registrations = HytaleServer.get().getCommandManager().getCommandRegistration();
        registrations.remove(command.getName().toLowerCase());
        command.aliases().forEach(alias -> registrations.remove(alias.toLowerCase()));
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public S createDummySender() {
        HytaleCommandSource platform = new HytaleCommandSource(ConsoleSender.INSTANCE);
        CommandSourceMapper mapper = config().sourceMapper();
        return (S) mapper.wrap(platform);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public S wrapSender(Object sender) {
        if (!(sender instanceof CommandSender cmdSender)) {
            throw new IllegalArgumentException("Sender object is not of type '" + CommandSender.class.getName() + "'");
        }
        HytaleCommandSource platform = new HytaleCommandSource(cmdSender);
        CommandSourceMapper mapper = config().sourceMapper();
        return (S) mapper.wrap(platform);
    }
}
