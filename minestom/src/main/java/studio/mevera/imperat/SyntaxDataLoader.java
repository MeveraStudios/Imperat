package studio.mevera.imperat;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.BinaryTag;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.minestom.server.color.Color;
import net.minestom.server.command.CommandSender;
import net.minestom.server.command.builder.CommandExecutor;
import net.minestom.server.command.builder.arguments.Argument;
import net.minestom.server.command.builder.condition.CommandCondition;
import net.minestom.server.command.builder.exception.ArgumentSyntaxException;
import net.minestom.server.command.builder.suggestion.SuggestionCallback;
import net.minestom.server.command.builder.suggestion.SuggestionEntry;
import net.minestom.server.coordinate.Point;
import net.minestom.server.entity.Entity;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.particle.Particle;
import net.minestom.server.utils.entity.EntityFinder;
import net.minestom.server.utils.location.RelativeVec;
import net.minestom.server.utils.time.TimeUnit;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.permissions.PermissionHolder;
import studio.mevera.imperat.responses.MinestomResponseKey;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.responses.ResponseRegistry;
import studio.mevera.imperat.util.priority.Priority;

import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.stream.Stream;

@SuppressWarnings("unchecked")
final class SyntaxDataLoader {

    /** Below the priority of a registration through the config, like the types the core brings along itself. */
    private final static Priority REPLACEABLE = Priority.LOW.plus(1);

    private final static Map<Type, MinestomArgTypeData> typeData = new HashMap<>();

    static {
            //register default type data for Minestom's built in argument types
        registerTypeData(String.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.String(id),
                MinestomResponseKey.INVALID_STRING, () -> "Invalid string '%input%'", "input");
        registerTypeData(Integer.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.Integer(id),
                MinestomResponseKey.INVALID_INTEGER, () -> "Invalid integer '%input%'", "input");
        registerTypeData(boolean.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.Boolean(id),
                ResponseKey.INVALID_BOOLEAN, () -> "Invalid boolean '%input%'", "input");
        registerTypeData(double.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.Double(id),
                MinestomResponseKey.INVALID_DOUBLE, () -> "Invalid double '%input%'", "input");
        registerTypeData(float.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.Float(id),
                MinestomResponseKey.INVALID_FLOAT, () -> "Invalid float '%input%'", "input");
        registerTypeData(long.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.Long(id),
                MinestomResponseKey.INVALID_LONG, () -> "Invalid long '%input%'", "input");
        registerTypeData(Long.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.Long(id),
                MinestomResponseKey.INVALID_LONG, () -> "Invalid long '%input%'", "input");
        registerTypeData(Enum.class, 1,
                (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.Enum(id, (Class<? extends Enum<?>>) type),
                ResponseKey.INVALID_ENUM, () -> "Invalid enum value '%input%'", "input");

            // Minestom specific types
        registerTypeData(() -> Color.class, 1, (type, id) -> PortableArgument.color(id),
                MinestomResponseKey.INVALID_COLOR, () -> "Invalid color '%input%'", "input");
            // No value of TimeUnit exists, it only holds constants of other types. The argument yields a Duration.
        registerTypeData(() -> TimeUnit.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.Time(id).map(time -> {
                    throw new ArgumentSyntaxException("Minestom's TimeUnit has no values; use java.time.Duration instead", "", 1);
                }),
                MinestomResponseKey.INVALID_TIME, () -> "Invalid time '%input%'", "input");
        registerTypeData(() -> Particle.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.Particle(id),
                MinestomResponseKey.INVALID_PARTICLE, () -> "Invalid particle '%input%'", "input");
        registerTypeData(() -> Block.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.BlockState(id),
                MinestomResponseKey.INVALID_BLOCK_STATE, () -> "Invalid block state '%input%'", "input");
        registerTypeData(UUID.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.UUID(id),
                ResponseKey.INVALID_UUID, () -> "Invalid UUID '%input%'", "input");
        registerTypeData(() -> ItemStack.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.ItemStack(id),
                MinestomResponseKey.INVALID_ITEM_STACK, () -> "Invalid item stack '%input%'", "input");
        registerTypeData(Component.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.Component(id),
                MinestomResponseKey.INVALID_COMPONENT, () -> "Invalid component '%input%'", "input");
        registerTypeData(() -> Entity.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.Entity(id).map(SyntaxDataLoader::firstEntity),
                MinestomResponseKey.INVALID_ENTITY, () -> "Invalid entity selector '%input%'", "input");

            // Coordinate types (3D and 2D)
            //Minestom does not differentiate between vec2 and vec3 arguments, so we will just use the 3D version for both and let the argument type handle the parsing.
        registerTypeData(() -> RelativeVec.class, 3, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.RelativeVec3(id),
                MinestomResponseKey.INVALID_RELATIVE_VEC, () -> "Invalid relative vector '%input%'", "input");
        registerTypeData(() -> Point.class, 3, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.RelativeBlockPosition(id)
                        .map((sender, position) -> position.fromSender(sender)),
                MinestomResponseKey.INVALID_BLOCK_POSITION, () -> "Invalid block position '%input%'", "input");

            // NBT types (using Adventure NBT, which is included with Minestom)
        registerTypeData(() -> BinaryTag.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.NBT(id),
                MinestomResponseKey.INVALID_NBT, () -> "Invalid NBT '%input%'", "input");
        registerTypeData(() -> CompoundBinaryTag.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.NbtCompound(id),
                MinestomResponseKey.INVALID_NBT_COMPOUND, () -> "Invalid NBT compound '%input%'", "input");

            // ResourceLocation (uses Adventure Key in modern Minestom)
        registerTypeData(Key.class, 1, (type, id) -> PortableArgument.key(id),
                MinestomResponseKey.INVALID_RESOURCE_LOCATION, () -> "Invalid resource location '%input%'", "input");

            // Users may already have an argument type of their own for these, which has to stay in charge.
        registerTypeData(REPLACEABLE, () -> TextColor.class, 1, (type, id) -> PortableArgument.textColor(id),
                MinestomResponseKey.INVALID_COLOR, () -> "Invalid color '%input%'", "input");
        registerTypeData(REPLACEABLE, () -> NamedTextColor.class, 1, (type, id) -> PortableArgument.namedColor(id),
                MinestomResponseKey.INVALID_COLOR, () -> "Invalid color '%input%'", "input");
        registerTypeData(REPLACEABLE, () -> Style.class, 1, (type, id) -> PortableArgument.style(id),
                MinestomResponseKey.INVALID_COLOR, () -> "Invalid color '%input%'", "input");
        registerTypeData(REPLACEABLE, () -> EntityFinder.class, 1, (type, id) -> net.minestom.server.command.builder.arguments.ArgumentType.Entity(id),
                MinestomResponseKey.INVALID_ENTITY, () -> "Invalid entity selector '%input%'", "input");
    }

    public static void registerTypeData(Type type, MinestomArgTypeData data) {
        typeData.put(type, data);
    }

    private static void registerTypeData(
            Type type, int numberOfArgs,
            BiFunction<Type, String, Object> argumentCreator,
            ResponseKey responseKey, Supplier<String> responseMessage, String... responsePlaceholders
    ) {
        registerTypeData(Priority.HIGH, () -> type, numberOfArgs, argumentCreator, responseKey, responseMessage, responsePlaceholders);
    }

    /** For the classes of Minestom, which the running version may not have. */
    private static void registerTypeData(
            Supplier<Type> type, int numberOfArgs,
            BiFunction<Type, String, Object> argumentCreator,
            ResponseKey responseKey, Supplier<String> responseMessage, String... responsePlaceholders
    ) {
        registerTypeData(Priority.HIGH, type, numberOfArgs, argumentCreator, responseKey, responseMessage, responsePlaceholders);
    }

    /**
     * Users bring their own Minestom version, and a class it does not have must only cost the one type that needs it.
     * That is why the type is looked up in here, and why {@code argumentCreator} returns an {@link Object}: if it
     * returned an {@link Argument}, the JVM would load the classes of all native arguments before it runs any code of
     * this class, to check that they are one.
     */
    private static void registerTypeData(
            Priority priority, Supplier<Type> type, int numberOfArgs,
            BiFunction<Type, String, Object> argumentCreator,
            ResponseKey responseKey, Supplier<String> responseMessage, String... responsePlaceholders
    ) {
        Type valueType;
        try {
            valueType = type.get();
        } catch (LinkageError missing) {
            // Then no command can have a parameter of this type either.
            return;
        }
        registerTypeData(valueType, new MinestomArgTypeData(
                valueType, (declaredType, id) -> createArgument(argumentCreator, declaredType, id), numberOfArgs, priority,
                responseKey, responseMessage, responsePlaceholders
        ));
    }

    private static Argument<?> createArgument(BiFunction<Type, String, Object> argumentCreator, Type type, String id) {
        try {
            return (Argument<?>) argumentCreator.apply(type, id);
        } catch (LinkageError missing) {
            throw new UnsupportedOperationException(String.format(
                    "Parameter '%s' cannot be of type %s: the running Minestom version does not have the argument for it."
                            + " Register an argument type of your own for this type.", id, type.getTypeName()), missing);
        }
    }

    private static Entity firstEntity(CommandSender sender, EntityFinder finder) {
        Entity entity;
        try {
            entity = finder.findFirstEntity(sender);
        } catch (RuntimeException nothingToSearch) {
            // Minestom fails on "@r" without players, and on a UUID if the sender is in no instance.
            entity = null;
        }
        if (entity == null) {
            throw new ArgumentSyntaxException("No entity was found", "", 1);
        }
        return entity;
    }

    public static <T> void migrateToImperatTypeData(MinestomImperat imperat) {
        typeData.forEach((type, argData)-> {
            MinestomArgumentType<T> imperatArgType = new MinestomArgumentType<>(
                    argData.minestomType(),
                    argData.argumentLoader(),
                    argData.numberOfArgsToConsume()
            );
            imperat.config().getArgumentTypeRegistry().registerResolver(type, () -> imperatArgType, argData.priority());
        });
    }

    /** Has to happen before the user sets texts of their own, which would be replaced otherwise. */
    static void registerDefaultResponses(ResponseRegistry responseRegistry) {
        typeData.values().forEach(argData -> responseRegistry.registerResponse(
                argData.responseKey(),
                argData.responseMessage(),
                argData.responsePlaceholders()
        ));
    }

    static CommandExecutor loadExecutor(MinestomImperat imperat) {
        return (sender, commandContext) -> {
            String input = commandContext.getInput();
            int index = input.indexOf(' ');
            String rawArgsOneLine = "";
            if (index != -1) {
                rawArgsOneLine = input.substring(input.indexOf(' '));
            }

            var imperatSender = imperat.wrapSender(sender);
            if (rawArgsOneLine.isBlank()) {
                imperat.execute(
                        imperatSender,
                        commandContext.getCommandName()
                );
            } else {
                imperat.execute(
                        imperatSender,
                        commandContext.getCommandName(),
                        rawArgsOneLine
                );
            }
        };
    }

    static @NotNull CommandCondition loadCondition(MinestomImperat imperat, PermissionHolder usage) {
        return (sender, _) -> imperat.config().getPermissionChecker().hasPermission(imperat.wrapSender(sender), usage);
    }

    /** Minestom only answers a player like this if it can read the words before, see {@link MinestomImperat}. */
    static SuggestionCallback loadCompletions(MinestomImperat<?> imperat) {
        return (sender, context, suggestion) -> {
            if (context.getInput().endsWith("\0")) {
                // Older versions count the character that they put behind a space, where nothing has been typed yet.
                suggestion.setLength(0);
            }
            for (var completion : imperat.complete(sender, context.getInput()).join()) {
                suggestion.addEntry(new SuggestionEntry(completion.value(), MinestomImperat.tooltipOf(completion)));
            }
        };
    }

    static Argument<?> argFromParameter(studio.mevera.imperat.command.arguments.Argument<?> parameter, String id) {
        if (parameter.isCommand()) {
            var names = Stream.concat(Stream.of(parameter.getName()), parameter.asCommand().aliases().stream());
            return net.minestom.server.command.builder.arguments.ArgumentType.Word(id).from(names.toArray(String[]::new));
        }

        if (parameter.isGreedy()) {
            return net.minestom.server.command.builder.arguments.ArgumentType.StringArray(id);
        }

        if (parameter.type().unmapped() instanceof MinestomArgumentType<?> minestomArgumentType) {
            return minestomArgumentType.getMinestomType(id);
        }

        return net.minestom.server.command.builder.arguments.ArgumentType.String(id);
    }

}
