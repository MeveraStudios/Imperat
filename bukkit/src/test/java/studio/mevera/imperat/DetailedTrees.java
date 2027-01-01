package studio.mevera.imperat;

import com.mojang.brigadier.tree.LiteralCommandNode;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.context.CommandSource;

import java.util.function.UnaryOperator;

/** Gives tests the tree in which every node asks for its own values. */
public final class DetailedTrees {

    private DetailedTrees() {
    }

    /** @param overloadsLeadOnTogether whether an argument leads on to what follows one of another overload, as it does for clients */
    public static <S extends CommandSource, BS> LiteralCommandNode<BS> detailedTree(
            BaseBrigadierManager<S> manager, Command<S> command, boolean overloadsLeadOnTogether
    ) {
        return manager.createTree(command, command.getName(), overloadsLeadOnTogether, UnaryOperator.identity());
    }
}
