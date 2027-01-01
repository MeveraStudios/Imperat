package net.minecraft.commands;

/** What the argument types of Minecraft 26.4 parse with. */
public interface ParseContext {

    static ParseContext of(CommandSourceStack stack) {
        return new Simple(stack);
    }

    CommandSourceStack legacyCommandSourceStack();

    record Simple(CommandSourceStack legacyCommandSourceStack) implements ParseContext {
    }
}
