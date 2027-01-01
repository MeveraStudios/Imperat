package studio.mevera.imperat.smoke;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.ArgumentTypes;

/** An argument that the clients get as a number between 0 and 100. Imperat itself takes any number. */
record Percent(int value) {

    static final ArgumentType<BukkitCommandSource, Percent> TYPE =
            ArgumentTypes.<BukkitCommandSource, Integer>numeric(Integer.class).map(Percent.class, Percent::new);
}
