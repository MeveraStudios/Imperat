package studio.mevera.imperat.backend.modern;

import com.mojang.brigadier.tree.LiteralCommandNode;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.BaseBrigadierManager;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.arguments.Argument;

/**
 * {@link BaseBrigadierManager} subclass for the legacy Brigadier path of Paper
 * (1.13–1.21.3 event hook).
 *
 * <p>That path emits raw Brigadier nodes against an opaque source class,
 * Paper's {@code BukkitBrigadierCommandSource}, and has no stable native
 * Java→Brigadier argument mapping. This class is the home of that
 * "string-everywhere, sender-routes-through-active-backend" tree builder.
 * Spigot can send fewer argument types, so the Commodore path has a builder of
 * its own.</p>
 *
 * <p>Sender wrapping delegates to {@link BukkitImperat#wrapSender(Object)},
 * which dispatches through the active {@code RegistrationCapability}.</p>
 *
 * <p>The client is told that every argument of our own types is a {@code string()}, see
 * {@link ServerParsedArgumentNode}.</p>
 *
 * @since 4.0.0
 */
public final class BukkitBrigadierManager<S extends BukkitCommandSource> extends BaseBrigadierManager<S> {

    private final BukkitImperat<S> bukkitImperat;

    public BukkitBrigadierManager(@NotNull BukkitImperat<S> bukkitImperat) {
        super(bukkitImperat);
        this.bukkitImperat = bukkitImperat;
    }

    @Override
    public @NotNull <BS> LiteralCommandNode<BS> parseCommandIntoNode(@NotNull Command<S> command, @NotNull String label) {
        return ServerParsedArgumentNode.copyOf(super.parseCommandIntoNode(command, label));
    }

    @Override
    public S wrapCommandSource(Object commandSource) {
        return bukkitImperat.wrapSender(commandSource);
    }

    @Override
    public @NotNull com.mojang.brigadier.arguments.ArgumentType<?> getArgumentType(
            @NotNull Argument<S> imperatArgument
    ) {
        return getStringArgType(imperatArgument);
    }
}
