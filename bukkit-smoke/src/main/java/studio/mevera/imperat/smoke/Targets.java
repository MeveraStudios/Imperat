package studio.mevera.imperat.smoke;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.ArgumentTypes;

/** An argument that the clients get as an entity selector, with the suggestions of Minecraft. */
record Targets(String selector) {

    static final ArgumentType<BukkitCommandSource, Targets> TYPE =
            ArgumentTypes.<BukkitCommandSource>string().map(Targets.class, Targets::new);
}
