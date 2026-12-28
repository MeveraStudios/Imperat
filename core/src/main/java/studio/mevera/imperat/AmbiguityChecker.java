package studio.mevera.imperat;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.tree.Node;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.exception.AmbiguousCommandException;
import studio.mevera.imperat.util.priority.Priority;

import java.lang.reflect.Type;
import studio.mevera.imperat.util.TypeUtility;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class AmbiguityChecker {

    private AmbiguityChecker() {
        throw new AssertionError();
    }

    static <S extends CommandSource> void checkAmbiguity(Command<S> command) {
        var rootNode = command.tree().rootNode();
        checkAmbiguity(command, rootNode);
    }

    private static <S extends CommandSource> void checkAmbiguity(Command<S> rootCommand, Node<S> node) {
        AmbiguityResult result = checkIsNodeAmbiguous(rootCommand.imperat(), node);
        if (result.isAmbiguous()) {
            throw new AmbiguousCommandException(rootCommand, node, result.argumentFormats());
        }

        checkShadowedOptionals(rootCommand, node);

        for (Node<S> child : node.getChildren()) {
            checkAmbiguity(rootCommand, child);
        }
    }

    /**
     * Optional arguments live inside one node, which keeps a single parser per name. Unlike
     * required arguments they cannot branch, so two pathways declaring the same optional
     * name with different types are rejected whatever their priorities are.
     */
    private static <S extends CommandSource> void checkShadowedOptionals(Command<S> rootCommand, Node<S> node) {
        Map<String, Argument<S>> declared = new HashMap<>();
        for (var pathway : node.getTerminalPathways()) {
            for (Argument<S> optional : pathway.getTailOptionalArguments()) {
                if (optional.isFlag()) {
                    continue;
                }
                Argument<S> first = declared.putIfAbsent(optional.getName(), optional);
                if (first != null && !TypeUtility.matches(first.valueType(), optional.valueType())) {
                    throw new AmbiguousCommandException(rootCommand, node, List.of(first.format(), optional.format()));
                }
            }
        }
    }

    private static <S extends CommandSource> AmbiguityResult checkIsNodeAmbiguous(
            @NotNull Imperat<S> imperat,
            @NotNull Node<S> node
    ) {
        if (node.isGreedy()) {
            boolean hasTrailingArguments = !node.isLeaf() || !node.getOptionalArguments().isEmpty();
            boolean isUnlimitedGreedy = node.getMainArgument().greedyLimit() == -1;
            if (isUnlimitedGreedy && hasTrailingArguments) {
                throw new AmbiguousCommandException(
                        "Greedy parameter '" + node.format() + "' must be the last parameter of the command pathway."
                );
            }
        }

        List<Argument<S>> siblingArguments = new ArrayList<>();
        for (Node<S> child : node.getChildren()) {
            siblingArguments.add(child.getMainArgument());
        }

        if (imperat.config().isStrictAmbiguityResolutionEnabled()) {
            siblingArguments.addAll(node.getOptionalArguments());

            if (siblingArguments.isEmpty()) {
                return AmbiguityResult.failure();
            }
            return detectAmbiguity(siblingArguments);
        } else {
            AmbiguityResult siblingResult = detectAmbiguity(siblingArguments);
            if (siblingResult.isAmbiguous()) {
                return siblingResult;
            }
            return detectOptionalPathwayAmbiguity(node);
        }
    }

    private static <S extends CommandSource> AmbiguityResult detectOptionalPathwayAmbiguity(@NotNull Node<S> node) {
        Map<Integer, List<Argument<S>>> optionalsByPosition = new LinkedHashMap<>();
        for (var pathway : node.getTerminalPathways()) {
            List<Argument<S>> optionals = pathway.getTailOptionalArguments();
            for (int i = 0; i < optionals.size(); i++) {
                optionalsByPosition.computeIfAbsent(i, ignored -> new ArrayList<>()).add(optionals.get(i));
            }
        }

        for (List<Argument<S>> positionalAlternatives : optionalsByPosition.values()) {
            AmbiguityResult result = detectAmbiguity(positionalAlternatives);
            if (result.isAmbiguous()) {
                return result;
            }
        }
        return AmbiguityResult.failure();
    }

    private static <S extends CommandSource> AmbiguityResult detectAmbiguity(Collection<? extends Argument<S>> arguments) {
        Set<Type> types = new HashSet<>();
        Set<Priority> priorities = new HashSet<>();
        int requiredCount = 0;
        int optionalCount = 0;
        List<String> formats = new ArrayList<>(arguments.size());
        int checkedArguments = 0;

        for (Argument<S> argument : arguments) {
            if (argument.isCommand() || isGreedyArgument(argument)) {
                continue;
            }

            if (argument.isRequired()) {
                requiredCount++;
            } else if (argument.isOptional()) {
                optionalCount++;
            }

            types.add(argument.valueType());
            priorities.add(argument.type().getPriority());
            formats.add(argument.format());
            checkedArguments++;
        }

        if (checkedArguments <= 1) {
            return AmbiguityResult.failure();
        }

        boolean allRequired = requiredCount == checkedArguments;
        boolean allOptional = optionalCount == checkedArguments;
        boolean allSameNature = allRequired || allOptional;
        return new AmbiguityResult(
                formats,
                allSameNature,
                types.size() < checkedArguments,
                priorities.size() < checkedArguments
        );
    }

    private static <S extends CommandSource> boolean isGreedyArgument(Argument<S> argument) {
        return argument.isGreedy() || argument.type().isGreedy(argument);
    }

    record AmbiguityResult(
            Collection<String> argumentFormats,
            boolean allSameNature,
            boolean hasDuplicateTypes,
            boolean hasDuplicatePriorities
    ) {

        static <S extends CommandSource> AmbiguityResult failure() {
            return new AmbiguityResult(Collections.emptyList(), false, false, false);
        }

        boolean isAmbiguous() {
            return argumentFormats.size() > 1 && allSameNature && (hasDuplicateTypes || hasDuplicatePriorities);
        }
    }
}