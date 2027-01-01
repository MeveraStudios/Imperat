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
 * (1.13–1.20.5 event hook).
 *
 * <p>That path emits raw Brigadier nodes against an opaque source class,
 * Paper's {@code BukkitBrigadierCommandSource}, and has no stable native
 * Java→Brigadier argument mapping. This class is the home of that
 * "string-everywhere, sender-routes-through-active-backend" tree builder.
 * The Commodore path has a builder of its own, because Spigot does not read
 * lines with the tree.</p>
 *
 * <p>The trees only have argument types that Minecraft can describe to the
 * client: subcommands stay literals, and the arguments and flags beside them
 * become one {@code greedyString()}, see {@link RestOfLineLiteral}.</p>
 *
 * <p>Sender wrapping delegates to {@link BukkitImperat#wrapSender(Object)},
 * which dispatches through the active {@code RegistrationCapability}.</p>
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
        return RestOfLineLiteral.copyOf(
                super.parseCommandIntoNode(command, label),
                createRestOfLineSuggestionProvider(command)
        );
    }

    @Override
    public S wrapCommandSource(Object commandSource) {
        return bukkitImperat.wrapSender(commandSource);
    }

    @Override
    protected boolean isPlaceholder(@NotNull S source) {
        return DataPackSender.isBehind(source);
    }

    @Override
    public @NotNull com.mojang.brigadier.arguments.ArgumentType<?> getArgumentType(
            @NotNull Argument<S> imperatArgument
    ) {
        return getStringArgType(imperatArgument);
    }
}
