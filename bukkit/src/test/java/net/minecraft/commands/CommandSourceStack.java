package net.minecraft.commands;

import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** The source of a command on Paper. */
public final class CommandSourceStack implements io.papermc.paper.command.brigadier.CommandSourceStack {

    private final CommandSender sender;

    public CommandSourceStack(CommandSender sender) {
        this.sender = sender;
    }

    @Override
    public @NotNull CommandSender getSender() {
        return sender;
    }

    @Override
    public @NotNull Location getLocation() {
        throw new UnsupportedOperationException();
    }

    @Override
    public @Nullable Entity getExecutor() {
        return sender instanceof Entity entity ? entity : null;
    }

    @Override
    public @NotNull io.papermc.paper.command.brigadier.CommandSourceStack withLocation(@NotNull Location location) {
        throw new UnsupportedOperationException();
    }

    @Override
    public @NotNull io.papermc.paper.command.brigadier.CommandSourceStack withExecutor(@NotNull Entity executor) {
        throw new UnsupportedOperationException();
    }
}
