package studio.mevera.imperat.smoke;

import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Description;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.selector.TargetSelector;

import java.util.List;

/**
 * Arguments that Imperat reads or completes with the types of Minecraft. Only the modern backend has them, so the self
 * test registers this command on the server.
 */
@RootCommand(ItemCommand.NAME)
@Description("Has arguments that Minecraft reads")
public final class ItemCommand {

    static final String NAME = "smokeitem";
    static final Scenario GIVE = new Scenario("item", "smokeitem give minecraft:stone 3", "item STONE amount=3");
    static final List<Scenario> SCENARIOS = List.of(
            GIVE,
            new Scenario("item-with-components", "smokeitem give minecraft:diamond_sword[damage=5] 1", "item DIAMOND_SWORD amount=1")
    );

    private final Answers answers;

    ItemCommand(@NotNull Answers answers) {
        this.answers = answers;
    }

    @SubCommand("give")
    public void give(BukkitCommandSource source, @Named("item") ItemStack item, @Named("amount") int amount) {
        answers.answer(source, "item " + item.getType() + " amount=" + amount);
    }

    @SubCommand("select")
    public void select(BukkitCommandSource source, @Named("targets") TargetSelector targets) {
        answers.answer(source, "select");
    }
}
