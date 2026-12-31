package studio.mevera.imperat.backend.modern;

import com.mojang.brigadier.tree.LiteralCommandNode;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.BaseBrigadierManager;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.arguments.Argument;

/**
 * Shared {@link BaseBrigadierManager} subclass for the non-modern-Paper
 * Brigadier paths (Paper 1.13–1.21.3 legacy event hook, and the
 * Spigot/Paper Commodore reflection bridge).
 *
 * <p>Both paths emit raw Brigadier nodes against an opaque source class
 * — Paper's {@code BukkitBrigadierCommandSource} for the legacy event,
 * NMS source for Commodore — and neither has a stable native
 * Java→Brigadier argument mapping. This class is the single home of
 * that "string-everywhere, sender-routes-through-active-backend" tree
 * builder, replacing the two private inner classes that previously
 * duplicated the implementation in
 * {@code PaperLegacyBrigadierRegistration} and {@code CommodoreRegistration}.</p>
 *
 * <p>The trees only have argument types that Minecraft can describe to the
 * client: subcommands stay literals, and the arguments and flags beside them
 * become one {@code greedyString()}, see {@link RestOfLineLiteral}.</p>
 *
 * <p>Sender wrapping delegates to {@link BukkitImperat#wrapSender(Object)},
 * which dispatches through the active {@code RegistrationCapability} —
 * so this class is backend-agnostic by design and works under both
 * legacy paths without per-path subclasses.</p>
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
    public @NotNull com.mojang.brigadier.arguments.ArgumentType<?> getArgumentType(
            @NotNull Argument<S> imperatArgument
    ) {
        return getStringArgType(imperatArgument);
    }
}
