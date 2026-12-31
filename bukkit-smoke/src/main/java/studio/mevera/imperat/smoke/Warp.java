package studio.mevera.imperat.smoke;

import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.ArgumentTypes;

import java.util.List;

/** A place that exists or not, read with a type that is derived from the one for strings. */
record Warp(String name) {

    static final List<String> NAMES = List.of("market", "mine", "spawn");

    static final ArgumentType<BukkitCommandSource, Warp> TYPE = ArgumentTypes.<BukkitCommandSource>string()
                                                                         .map(Warp.class, Warp::find)
                                                                         .withSuggestions((context, argument) -> NAMES);

    private static @Nullable Warp find(String name) {
        return NAMES.contains(name) ? new Warp(name) : null;
    }
}
