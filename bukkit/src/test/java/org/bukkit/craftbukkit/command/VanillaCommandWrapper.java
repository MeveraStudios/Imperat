package org.bukkit.craftbukkit.command;

import net.minecraft.commands.CommandSourceStack;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;

/** Knows the senders of the server itself. */
public final class VanillaCommandWrapper {

    private VanillaCommandWrapper() {
    }

    public static CommandSourceStack getListener(CommandSender sender) {
        if (sender instanceof Player || sender instanceof ConsoleCommandSender) {
            return new CommandSourceStack(sender);
        }
        throw new IllegalArgumentException("Cannot make " + sender + " a vanilla command listener");
    }
}
