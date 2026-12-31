package studio.mevera.imperat;

import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgumentType;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import org.checkerframework.checker.nullness.compatqual.NonNullDecl;
import studio.mevera.imperat.annotations.RequireConfirmation;
import studio.mevera.imperat.annotations.base.element.ParseElement;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.EnumArgument;
import studio.mevera.imperat.command.arguments.type.NumberArgument;
import studio.mevera.imperat.type.HytaleArgumentType;
import studio.mevera.imperat.util.TypeUtility;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class InternalHytaleCommand<S extends HytaleCommandSource> extends CommandBase {

    private final HytaleImperat<S> imperat;

    InternalHytaleCommand(HytaleImperat<S> imperat, List<Argument<S>> variant) {
        super("");
        this.imperat = imperat;
        for (var p : variant) {
            withRequiredArg(p.getName(), p.getDescription().getValueOrElse(""), loadArgType(p));
        }
    }

    InternalHytaleCommand(HytaleImperat<S> imperat, Command<S> imperatCmd) {
        super(imperatCmd.getName().toLowerCase(), imperatCmd.getDescription().getValueOrElse(""), requiresConfirmation(imperatCmd));
        this.imperat = imperat;
        setAllowsExtraArguments(true); //TODO IN THE FUTURE , WE MAY NOT ACTUALLY NEED THIS UNLESS THERE'S A GREEDY ARG IN ANY TYPE OF USAGE
        addAliases(imperatCmd.aliases().toArray(String[]::new));

        String cmdPerm;
        if ((cmdPerm = imperatCmd.getPrimaryPermission()) != null) {
            this.requirePermission(cmdPerm);
        }

        //add the required args
        this.deduceVariants(imperatCmd);

        //add the sub commands
        this.hookSubcommands(imperatCmd);
    }

    /**
     * Determines whether the given command requires user confirmation before execution.
     * <p>
     * A command is considered to require confirmation if its underlying annotated element
     * is annotated with {@link RequireConfirmation}. If the command is not annotated at
     * all (i.e., {@code imperatCmd.isAnnotated()} returns {@code false}), this method
     * will return {@code false}, meaning no confirmation is required.
     *
     * @param imperatCmd the command definition whose confirmation requirement should be checked
     * @return {@code true} if the command's annotated element is annotated with
     *         {@link RequireConfirmation}, {@code false} otherwise
     */
    private static <S extends HytaleCommandSource> boolean requiresConfirmation(Command<S> imperatCmd) {
        if (!imperatCmd.isAnnotated()) {
            return false;
        }
        ParseElement<?> annotatedElement = imperatCmd.getAnnotatedElement();
        assert annotatedElement != null;
        return annotatedElement.isAnnotationPresent(RequireConfirmation.class);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <S extends HytaleCommandSource> ArgumentType<?> loadArgType(Argument<S> parameter) {
        // A mapped type is entered like the type it was mapped from, also when only one of the two is a number.
        var inputType = parameter.type().unmapped();
        boolean mapped = inputType != parameter.type();
        final Type type = inputType.type();
        if (inputType instanceof EnumArgument EnumArgument) {
            var typeStr = type.getTypeName();
            var enumTypeName = typeStr.substring(typeStr.lastIndexOf('.') + 1);
            return ArgTypes.forEnum(enumTypeName, EnumArgument.wrappedType().getRawType());
        }

        if (mapped ? inputType instanceof NumberArgument<?, ?> : parameter.isNumeric()) {
            if (TypeUtility.matches(type, Double.class)) {
                return ArgTypes.DOUBLE;
            } else if (TypeUtility.matches(type, Float.class)) {
                return ArgTypes.FLOAT;
            } else {
                return ArgTypes.INTEGER;
            }
        } else {
            if (inputType instanceof HytaleArgumentType<?> hytaleArgumentType) {
                return hytaleArgumentType.getHytaleArgType();
            }
        }
        return ArgTypes.STRING;
    }

    //we split each usage INTO variants
    //the main usage will be split into multiple usages
    private void deduceVariants(Command<S> imperatCmd) {
        for (CommandPathway<S> mainUsage : imperatCmd.getDedicatedPathways()) {
            Map<Integer, Argument<S>> optionals = new HashMap<>();
            for (int i = 0; i < mainUsage.size(); i++) {
                var parameter = mainUsage.getArgumentAt(i);
                assert parameter != null;
                if (parameter.isOptional() && i != mainUsage.size() - 1) {
                    optionals.put(i, parameter);
                } else if (parameter.isOptional()) {
                    //last optional
                    withOptionalArg(parameter.getName(), parameter.getDescription().getValueOrElse(""), loadArgType(parameter));
                    break;
                }
                withRequiredArg(parameter.getName(), parameter.getDescription().getValueOrElse(""), loadArgType(parameter));
            }


            List<List<Argument<S>>> parameterVariants = new ArrayList<>();
            for (int i = 0; i < mainUsage.size(); i++) {
                var parameter = mainUsage.getArgumentAt(i);
                assert parameter != null;
                if (optionals.get(i) != null) {
                    //add to a new variant , then remove and skip
                    List<Argument<S>> variant = new ArrayList<>();
                    for (int j = 0; j < mainUsage.size(); j++) {
                        var p = mainUsage.getArgumentAt(j);
                        if (j != i) {
                            variant.add(p);
                        }
                    }
                    parameterVariants.add(variant);
                    optionals.remove(i);
                }
            }


            for (var variant : parameterVariants) {
                addUsageVariant(new InternalHytaleCommand<>(imperat, variant));
            }
        }
    }


    private void hookSubcommands(Command<S> imperatCmd) {
        for (var sub : imperatCmd.getSubCommands()) {
            this.addSubCommand(new InternalHytaleCommand<>(imperat, sub));
        }
    }

    @Override
    protected void executeSync(@NonNullDecl CommandContext commandContext) {
        imperat.execute(
                imperat.wrapSender(commandContext.sender()),
                commandContext.getInputString()
        );
    }
}
