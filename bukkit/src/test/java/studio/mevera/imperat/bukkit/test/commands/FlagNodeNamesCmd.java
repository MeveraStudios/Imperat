package studio.mevera.imperat.bukkit.test.commands;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Format;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.arguments.Either;

/**
 * Arguments and literals that carry the names of the nodes flags are built from. Requires
 * {@link QuadCoordArgumentType} to be registered for {@link QuadCoord}.
 */
@RootCommand("names")
public final class FlagNodeNamesCmd {

    @Execute
    public void root(
            BukkitCommandSource source,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    @SubCommand("plain")
    public void plain(
            BukkitCommandSource source,
            @Named("item") String item,
            @Optional @Named("target") String target,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    @SubCommand("switches")
    public void switchArgument(
            BukkitCommandSource source,
            @Named("switch") String name,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    @SubCommand("flags")
    public void flagArgument(
            BukkitCommandSource source,
            @Named("flag") String name,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    @SubCommand("values")
    public void valueArgument(
            BukkitCommandSource source,
            @Named("flag_value") String name,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    @SubCommand("all")
    public void allNames(
            BukkitCommandSource source,
            @Named("switch") String first,
            @Named("flag") String second,
            @Named("flag_value") String third,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    @SubCommand("optionals")
    public void optionals(
            BukkitCommandSource source,
            @Named("item") String item,
            @Optional @Named("switch") String first,
            @Optional @Named("flag") Integer second,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    /** Four tokens, always: only the first can stand beside a flag. */
    @SubCommand("parts")
    public void formatParts(
            BukkitCommandSource source,
            @Named("where") @Format("<switch flag y w>") QuadCoord where,
            @Named("label") String label,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    /** One or four tokens: after the first come the flags, the second token, or the label. */
    @SubCommand("either")
    public void formatPartNamedLikeTheNextArgument(
            BukkitCommandSource source,
            @Named("where") @Format("<x switch flag w>") Either<QuadCoord, String> where,
            @Named("switch") String label,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    @SubCommand("eitherlast")
    public void optionalFormatParts(
            BukkitCommandSource source,
            @Optional @Named("where") @Format("<flag switch y w>") Either<QuadCoord, String> where,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    @SubCommand("typed")
    public void numberOverload(
            BukkitCommandSource source,
            @Named("value") Integer value,
            @Named("flag") String unit,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    @SubCommand("typed")
    public void booleanOverload(
            BukkitCommandSource source,
            @Named("value") Boolean value,
            @Named("reason") String reason,
            @Named("switch") String mode,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    @SubCommand("mixed")
    public void optionalOverload(
            BukkitCommandSource source,
            @Named("item") String item,
            @Optional @Named("switch") Integer count,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    @SubCommand("mixed")
    public void requiredOverload(
            BukkitCommandSource source,
            @Named("item") String item,
            @Named("switch") Boolean state,
            @Named("reason") String reason,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    @SubCommand("split")
    public void valueFlagOverload(
            BukkitCommandSource source,
            @Named("flag") Integer value,
            @Flag("amount") Integer amount
    ) {
    }

    @SubCommand("split")
    public void switchOverload(
            BukkitCommandSource source,
            @Named("flag") Boolean value,
            @Named("switch") String reason,
            @Switch("silent") boolean silent
    ) {
    }
}
