package net.minecraft.server;

import net.minecraft.commands.CommandDispatcher;

/** The two dispatchers of a Spigot server. They are the same one until it has enabled all plugins. */
public final class MinecraftServer {

    /** Added by CraftBukkit under this name. */
    public final CommandDispatcher vanillaCommandDispatcher = new CommandDispatcher();
    public CommandDispatcher commandDispatcher = vanillaCommandDispatcher;

    public CommandDispatcher getCommandDispatcher() {
        return commandDispatcher;
    }
}
