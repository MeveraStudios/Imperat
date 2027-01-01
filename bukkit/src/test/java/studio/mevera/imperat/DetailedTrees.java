package studio.mevera.imperat;

import com.mojang.brigadier.tree.LiteralCommandNode;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.context.CommandSource;

/** Gives tests the tree in which every node asks for its own values. */
public final class DetailedTrees {

    private DetailedTrees() {
    }

    public static <S extends CommandSource, BS> LiteralCommandNode<BS> detailedTree(BaseBrigadierManager<S> manager, Command<S> command) {
        return manager.createDetailedTree(command, command.getName());
    }
}
