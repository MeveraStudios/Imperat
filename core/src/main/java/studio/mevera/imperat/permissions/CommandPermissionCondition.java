package studio.mevera.imperat.permissions;

import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.util.Pair;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

public class CommandPermissionCondition {

    private final static String AND_SYMBOL = "&";
    private final static String OR_SYMBOL = "|";
    private final static String NOT_SYMBOL = "!";
    private final List<CommandPermissionCondition> children = new ArrayList<>();
    private final String permission;  // leaf node
    private final Operator operator;
    // --- Constructors ---
    private CommandPermissionCondition() {  // empty constructor
        this.permission = null;
        this.operator = null;
    }

    private CommandPermissionCondition(String permission) { // leaf node
        this.permission = permission.trim();
        this.operator = null;
    }

    private CommandPermissionCondition(Operator operator, CommandPermissionCondition... conditions) { // composite
        this.permission = null;
        this.operator = operator;
        this.children.addAll(Arrays.asList(conditions));
        if (operator == Operator.NOT && children.size() != 1) {
            throw new IllegalArgumentException("NOT operator must have exactly one child");
        }
    }

    public static CommandPermissionCondition has(String perm) {
        return new CommandPermissionCondition(perm);
    }

    // --- Static helpers: all / allOr for strings ---
    public static CommandPermissionCondition all(List<String> perms) {
        if (perms.isEmpty()) {
            throw new IllegalArgumentException("Permission list cannot be empty");
        }
        CommandPermissionCondition result = new CommandPermissionCondition(perms.get(0));
        for (int i = 1; i < perms.size(); i++) {
            result = result.and(perms.get(i));
        }
        return result;
    }

    public static CommandPermissionCondition all(String... perms) {
        return all(Arrays.asList(perms));
    }

    public static CommandPermissionCondition allOr(List<String> perms) {
        if (perms.isEmpty()) {
            throw new IllegalArgumentException("Permission list cannot be empty");
        }
        CommandPermissionCondition result = new CommandPermissionCondition(perms.get(0));
        for (int i = 1; i < perms.size(); i++) {
            result = result.or(perms.get(i));
        }
        return result;
    }

    public static CommandPermissionCondition allOr(String... perms) {
        return allOr(Arrays.asList(perms));
    }

    // --- Static helpers: all / allOr for conditions ---
    public static CommandPermissionCondition all(CommandPermissionCondition... conditions) {
        if (conditions.length == 0) {
            throw new IllegalArgumentException("Condition list cannot be empty");
        }
        CommandPermissionCondition result = conditions[0];
        for (int i = 1; i < conditions.length; i++) {
            result = new CommandPermissionCondition(Operator.AND, result, conditions[i]);
        }
        return result;
    }

    public static CommandPermissionCondition allOr(CommandPermissionCondition... conditions) {
        if (conditions.length == 0) {
            throw new IllegalArgumentException("Condition list cannot be empty");
        }
        CommandPermissionCondition result = conditions[0];
        for (int i = 1; i < conditions.length; i++) {
            result = new CommandPermissionCondition(Operator.OR, result, conditions[i]);
        }
        return result;
    }

    public static CommandPermissionCondition empty() {
        return new CommandPermissionCondition() {
            @Override
            public <S extends CommandSource> boolean has(S source, PermissionChecker<S> checker) {
                return true;
            }

            @Override
            public <S extends CommandSource> Pair<String, Boolean> check(S source, PermissionChecker<S> checker) {
                return new Pair<>(null, true);
            }

            @Override
            public List<String> collectPermissionsUsedOnConditions() {
                return Collections.emptyList();
            }

            @Override
            public String toString() {
                return "TRUE";
            }
        };
    }

    /**
     * Parses a permission expression built from {@code &}, {@code |}, {@code !} and parentheses,
     * with the usual precedence ({@code !} over {@code &} over {@code |}). A blank expression means
     * "no restriction".
     *
     * @param text the expression
     * @return the parsed condition
     * @throws IllegalArgumentException if the expression has a missing operand or unbalanced
     * parentheses. Doubled operators such as {@code ||} are rejected as a missing operand.
     */
    public static CommandPermissionCondition fromText(String text) {
        if (text.isBlank()) {
            return empty();
        }
        return new Parser(text).parse();
    }

    /** Recursive descent: {@code or := and ('|' and)*; and := unary ('&' unary)*}. */
    private static final class Parser {

        private final String text;
        private int position;

        private Parser(String text) {
            this.text = text;
        }

        private CommandPermissionCondition parse() {
            CommandPermissionCondition result = parseOr();
            if (position < text.length()) {
                throw error("Unexpected '" + text.charAt(position) + "'");
            }
            return result;
        }

        private CommandPermissionCondition parseOr() {
            CommandPermissionCondition result = parseAnd();
            while (accept(OR_SYMBOL)) {
                result = new CommandPermissionCondition(Operator.OR, result, parseAnd());
            }
            return result;
        }

        private CommandPermissionCondition parseAnd() {
            CommandPermissionCondition result = parseUnary();
            while (accept(AND_SYMBOL)) {
                result = new CommandPermissionCondition(Operator.AND, result, parseUnary());
            }
            return result;
        }

        private CommandPermissionCondition parseUnary() {
            if (accept(NOT_SYMBOL)) {
                return new CommandPermissionCondition(Operator.NOT, parseUnary());
            }
            if (accept("(")) {
                CommandPermissionCondition grouped = parseOr();
                if (!accept(")")) {
                    throw error("Missing ')'");
                }
                return grouped;
            }
            int start = position;
            while (position < text.length() && "&|()".indexOf(text.charAt(position)) < 0) {
                position++;
            }
            String name = text.substring(start, position).trim();
            if (name.isEmpty()) {
                throw error("Missing permission");
            }
            return new CommandPermissionCondition(name);
        }

        /** Consumes {@code symbol} if it is the next non-blank character. */
        private boolean accept(String symbol) {
            while (position < text.length() && Character.isWhitespace(text.charAt(position))) {
                position++;
            }
            if (text.startsWith(symbol, position)) {
                position += symbol.length();
                return true;
            }
            return false;
        }

        private IllegalArgumentException error(String reason) {
            return new IllegalArgumentException(
                    reason + " at position " + position + " of permission expression '" + text + "'"
            );
        }
    }

    // --- Fluent API (String versions) ---
    public CommandPermissionCondition and(String... perms) {
        return new CommandPermissionCondition(Operator.AND, this, all(perms));
    }

    public CommandPermissionCondition or(String... perms) {
        return new CommandPermissionCondition(Operator.OR, this, allOr(perms));
    }

    // --- Fluent API (Condition versions) ---
    public CommandPermissionCondition and(CommandPermissionCondition... conditions) {
        return new CommandPermissionCondition(Operator.AND, this, all(conditions));
    }

    public CommandPermissionCondition or(CommandPermissionCondition... conditions) {
        return new CommandPermissionCondition(Operator.OR, this, allOr(conditions));
    }

    public CommandPermissionCondition not() {
        return new CommandPermissionCondition(Operator.NOT, this);
    }

    /**
     * A permission that every source passing this condition holds, if there is one. It is what a
     * platform can safely check on its own: it never rejects a source that this condition accepts.
     * Alternatives such as {@code a|b} and negations such as {@code !a} have none.
     */
    public Optional<String> requiredPermission() {
        if (permission != null) {
            return Optional.of(permission).filter(name -> !name.isEmpty());
        }
        if (operator == Operator.AND) {
            return children.stream()
                           .map(CommandPermissionCondition::requiredPermission)
                           .flatMap(Optional::stream)
                           .findFirst();
        }
        if (operator == Operator.OR) {
            var required = children.stream().map(CommandPermissionCondition::requiredPermission).distinct().toList();
            return required.size() == 1 ? required.getFirst() : Optional.empty();
        }
        return Optional.empty();
    }

    /** Whether {@code other} is this condition or one of the conditions it is a conjunction of. */
    public boolean requires(CommandPermissionCondition other) {
        return toString().equals(other.toString())
                       || operator == Operator.AND && children.stream().anyMatch(child -> child.requires(other));
    }

    // --- Evaluate ---
    public <S extends CommandSource> boolean has(S source, PermissionChecker<S> checker) {
        return check(source, checker).right();
    }

    public <S extends CommandSource> Pair<String, Boolean> check(S source, PermissionChecker<S> checker) {
        if (permission != null) {
            boolean hasPermission = checker.hasPermission(source, permission);
            return new Pair<>(hasPermission ? null : permission, hasPermission);
        }

        return switch (operator) {
            case AND -> evaluateAnd(source, checker);
            case OR -> evaluateOr(source, checker);
            case NOT -> evaluateNot(source, checker);
            default -> throw new IllegalStateException("Unknown operator");
        };
    }

    private <S extends CommandSource> Pair<String, Boolean> evaluateAnd(S source, PermissionChecker<S> checker) {
        for (CommandPermissionCondition child : children) {
            Pair<String, Boolean> result = child.check(source, checker);
            if (!result.right()) {
                return result;
            }
        }
        return new Pair<>(null, true);
    }

    private <S extends CommandSource> Pair<String, Boolean> evaluateOr(S source, PermissionChecker<S> checker) {
        Pair<String, Boolean> firstFailure = null;
        for (CommandPermissionCondition child : children) {
            Pair<String, Boolean> result = child.check(source, checker);
            if (result.right()) {
                return new Pair<>(null, true);
            }
            if (firstFailure == null) {
                firstFailure = result;
            }
        }
        return firstFailure == null ? new Pair<>(null, false) : firstFailure;
    }

    private <S extends CommandSource> Pair<String, Boolean> evaluateNot(S source, PermissionChecker<S> checker) {
        Pair<String, Boolean> childResult = children.get(0).check(source, checker);
        if (childResult.right()) {
            return new Pair<>(childResult.left(), false);
        }
        return new Pair<>(null, true);
    }

    @Override
    public String toString() {
        if (permission != null) {
            return permission;
        }
        return switch (operator) {
            case AND -> "(" + children.stream().map(Object::toString).collect(Collectors.joining(" & ")) + ")";
            case OR -> "(" + children.stream().map(Object::toString).collect(Collectors.joining(" | ")) + ")";
            case NOT -> "(!" + children.get(0).toString() + ")";
            default -> "";
        };
    }

    /**
     * Recursively collects all permission strings used in this condition and its children.
     * @return a list of all permissions used in this condition tree.
     */
    public List<String> collectPermissionsUsedOnConditions() {
        List<String> perms = new ArrayList<>();

        if (this.permission != null && !this.permission.isEmpty()) {
            perms.add(this.permission);
        }

        for (CommandPermissionCondition child : children) {
            perms.addAll(child.collectPermissionsUsedOnConditions());
        }

        return perms;
    }

    private enum Operator {AND, OR, NOT}
}
