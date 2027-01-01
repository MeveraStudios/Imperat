package net.minecraft.commands;

import org.bukkit.command.CommandSender;

/** The source that Spigot passes to its Brigadier nodes. */
public record CommandListenerWrapper(CommandSender getBukkitSender) {
}
