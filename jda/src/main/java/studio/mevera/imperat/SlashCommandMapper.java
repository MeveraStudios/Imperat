package studio.mevera.imperat;

import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandGroupData;
import net.dv8tion.jda.api.utils.data.DataArray;
import net.dv8tion.jda.api.utils.data.DataObject;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.BooleanArgument;
import studio.mevera.imperat.command.tree.Node;
import studio.mevera.imperat.command.tree.walk.NamedTreeParser;
import studio.mevera.imperat.type.MemberArgument;
import studio.mevera.imperat.type.RoleArgument;
import studio.mevera.imperat.type.UserArgument;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Converts Imperat {@link Command} usages into JDA slash command data.
 */
final class SlashCommandMapper {

    /** What the names, descriptions and values of one command may add up to. */
    private static final int MAX_COMMAND_LENGTH = 8000;

    private final JdaCommandSettings settings;

    SlashCommandMapper() {
        this(JdaCommandSettings.NONE);
    }

    SlashCommandMapper(JdaCommandSettings settings) {
        this.settings = settings;
    }

    CommandData toSlashData(Command<JdaCommandSource> command) {
        return mapCommand(command).commandData();
    }

    /**
     * @throws IllegalArgumentException if Discord has no way to show the command, such as a third level of
     *                                  subcommands whose joined name is taken or too long
     */
    SlashMapping mapCommand(Command<JdaCommandSource> command) {
        try {
            return createFittingMapping(command);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "The command '" + command.getName() + "' cannot be a slash command: " + e.getMessage(), e);
        }
    }

    /**
     * Discord refuses a command that is too long, and with it every other command of the bot. As choices are only a
     * help, the lists with the most text are left out until the command fits.
     */
    private SlashMapping createFittingMapping(Command<JdaCommandSource> command) {
        SlashMapping mapping = createMapping(command, Integer.MAX_VALUE);
        DataObject data = mapping.commandData().toData();
        int longest = longestChoicesIn(data);
        while (longest > 0 && lengthOf(data) > MAX_COMMAND_LENGTH) {
            mapping = createMapping(command, longest - 1);
            data = mapping.commandData().toData();
            longest = longestChoicesIn(data);
        }
        return mapping;
    }

    /** @return how much text the names of the choices of one option have at most, 0 if there are no choices */
    private static int longestChoicesIn(DataObject data) {
        int own = objectsIn(data, "choices").mapToInt(choice -> choice.getString("name").length()).sum();
        return Math.max(own, objectsIn(data, "options").mapToInt(SlashCommandMapper::longestChoicesIn).max().orElse(0));
    }

    private static Stream<DataObject> objectsIn(DataObject data, String key) {
        return data.optArray(key).orElseGet(DataArray::empty).stream(DataArray::getObject);
    }

    /** The length that Discord counts for a command, an option or a choice with everything inside it. */
    private static int lengthOf(DataObject data) {
        int length = 0;
        for (String key : List.of("name", "description", "value")) {
            length += data.getString(key, "").length();
        }
        for (String key : List.of("options", "choices")) {
            length += objectsIn(data, key).mapToInt(SlashCommandMapper::lengthOf).sum();
        }
        return length;
    }

    /** @param maxLength an option whose choices have more text than this is published without them */
    private SlashMapping createMapping(Command<JdaCommandSource> command, int maxLength) {
        String commandName = command.getName().toLowerCase();

        SlashCommandData data = Commands.slash(commandName, command.getDescription().getValueOrElse("N/A"));
        data.setDefaultPermissions(settings.defaultPermissionsOf(command));
        List<UsagePath> usagePaths = collectUsagePaths(command, List.of(), List.of());
        Set<List<String>> privatePaths = usagePaths.stream()
                                                 .filter(UsagePath::repliesPrivately)
                                                 .map(UsagePath::path)
                                                 .collect(Collectors.toSet());
        Map<InvocationKey, Invocation> invocations = new LinkedHashMap<>();

        boolean onlyRootLevel = usagePaths.stream().allMatch(usage -> usage.path().isEmpty());
        if (onlyRootLevel) {
            OptionsBuild options = mergeOptions(usagePaths, maxLength);
            if (!options.options().isEmpty()) {
                data.addOptions(options.options());
            }
            invocations.put(new InvocationKey(null, null), options.invocation(List.of()));
            return new SlashMapping(commandName, data, invocations, privatePaths);
        }

        Map<List<String>, UsageBucket> buckets = bucketize(usagePaths);
        buckets.forEach((path, bucket) -> {
            if (hasSubcommands(path, buckets.keySet())) {
                return; // Discord cannot run a command or a group that has subcommands.
            }

            if (path.size() == 1) {
                OptionsBuild options = bucket.toOptions(maxLength);
                SubcommandData sub = new SubcommandData(path.get(0), bucket.description());
                sub.addOptions(options.options());
                data.addSubcommands(sub);
                invocations.put(new InvocationKey(null, path.get(0)), options.invocation(path));
                return;
            }

            String groupName = path.get(0);
            String subName = String.join("-", path.subList(1, path.size()));
            SubcommandGroupData group = data.getSubcommandGroups().stream()
                                                .filter(existing -> existing.getName().equals(groupName))
                                                .findFirst()
                                                .orElseGet(() -> {
                                                    SubcommandGroupData created = new SubcommandGroupData(groupName, bucket.description());
                                                    data.addSubcommandGroups(created);
                                                    return created;
                                                });

            OptionsBuild options = bucket.toOptions(maxLength);
            SubcommandData sub = new SubcommandData(subName, bucket.description());
            sub.addOptions(options.options());
            group.addSubcommands(sub);
            invocations.put(new InvocationKey(groupName, subName), options.invocation(path));
        });

        return new SlashMapping(commandName, data, invocations, privatePaths);
    }

    private static boolean hasSubcommands(List<String> path, Collection<List<String>> paths) {
        return paths.stream().anyMatch(other -> other.size() > path.size() && other.subList(0, path.size()).equals(path));
    }

    private Map<List<String>, UsageBucket> bucketize(Collection<UsagePath> usagePaths) {
        Map<List<String>, UsageBucket> buckets = new LinkedHashMap<>();
        for (UsagePath usage : usagePaths) {
            UsageBucket bucket = buckets.computeIfAbsent(usage.path(), key -> new UsageBucket());
            bucket.setDescriptionIfAbsent(usage.description());
            bucket.includeUsage(usage.parameters());
            bucket.includeFlags(usage.flags());
            if (usage.hasLiterals()) {
                bucket.makeNewOptionsOptional();
            }
        }
        return buckets;
    }

    private OptionsBuild mergeOptions(Collection<UsagePath> usagePaths, int maxLength) {
        UsageBucket bucket = new UsageBucket();
        usagePaths.forEach(usage -> {
            bucket.includeUsage(usage.parameters());
            bucket.includeFlags(usage.flags());
        });
        return bucket.toOptions(maxLength);
    }

    private List<UsagePath> collectUsagePaths(
            Command<JdaCommandSource> command,
            List<String> path,
            List<Argument<JdaCommandSource>> inherited
    ) {
        List<UsagePath> paths = new ArrayList<>();
        List<Argument<JdaCommandSource>> inheritedForChildren = new ArrayList<>(inherited);

        for (CommandPathway<JdaCommandSource> usage : command.getDedicatedPathways()) {
            List<String> usagePath = new ArrayList<>(path);
            List<Argument<JdaCommandSource>> parameters = new ArrayList<>();
            // The pathways of @PathwayCommand belong to the root and hold their literals as arguments.
            splitLiterals(usage.getArguments(), usagePath, parameters);

            if (NamedTreeParser.isInheritedBySubcommands(usage)) {
                inheritedForChildren.addAll(parameters);
            }
            boolean hasLiterals = usagePath.size() > path.size();
            if (!hasLiterals && !command.getSubCommands().isEmpty()) {
                continue;
            }

            parameters.addAll(0, inherited);
            paths.add(new UsagePath(
                    List.copyOf(usagePath),
                    List.copyOf(parameters),
                    List.copyOf(usage.getFlagExtractor().getRegisteredFlags()),
                    usage.getDescription().getValueOrElse("N/A"),
                    hasLiterals,
                    settings.repliesPrivately(usage)
            ));
        }

        for (Command<JdaCommandSource> sub : command.getSubCommands()) {
            List<String> childPath = new ArrayList<>(path);
            List<Argument<JdaCommandSource>> inheritedBySub = new ArrayList<>(inheritedForChildren);
            splitLiterals(argumentsBefore(sub, command), childPath, inheritedBySub);
            childPath.add(sub.getName().toLowerCase());
            paths.addAll(collectUsagePaths(sub, childPath, inheritedBySub));
        }
        return paths;
    }

    /** The class that tells what the member enters. For a mapped type that is not the class of its value. */
    static Class<?> inputClass(ArgumentType<JdaCommandSource, ?> type) {
        return type.unmapped().wrappedType().getRawType();
    }

    /**
     * Same as {@link #inputClass}, but an {@code Optional} or a future stands for the value inside it if the option of
     * that value lets everything through that the command reads. Otherwise it stays an option for text.
     */
    private static Class<?> optionClass(ArgumentType<JdaCommandSource, ?> type, OptionLimits limits) {
        ArgumentType<?, ?> reader = OptionLimits.typeThatReads(type);
        return hasOptionForAllInput(reader, limits) ? reader.wrappedType().getRawType() : inputClass(type);
    }

    /** What a type of the bot reads is unknown, and a whole number may be too large for Discord, such as an ID. */
    private static boolean hasOptionForAllInput(ArgumentType<?, ?> type, OptionLimits limits) {
        if (OptionLimits.isBuiltInNumber(type)) {
            Class<?> number = type.wrappedType().getRawType();
            return number != Long.class && number != BigInteger.class || limits.fitIntoInteger();
        }
        return type instanceof BooleanArgument<?>
                       || type instanceof UserArgument
                       || type instanceof MemberArgument
                       || type instanceof RoleArgument;
    }

    /** Adds the names of the literals to {@code path} and the other arguments to {@code parameters}. */
    private static void splitLiterals(
            List<Argument<JdaCommandSource>> arguments,
            List<String> path,
            List<Argument<JdaCommandSource>> parameters
    ) {
        for (Argument<JdaCommandSource> argument : arguments) {
            if (argument.isCommand()) {
                path.add(argument.getName().toLowerCase());
            } else {
                parameters.add(argument);
            }
        }
    }

    /**
     * What stands between the command and its subcommand if that one is attached to an argument: the literals and
     * arguments of the command's own pathways up to there.
     *
     * <p>The tree may also have the subcommand behind a sibling that takes an argument of the same name. Then the
     * result is empty: shown behind the sibling, it would make that one a group, which Discord cannot run.</p>
     */
    private static List<Argument<JdaCommandSource>> argumentsBefore(
            Command<JdaCommandSource> sub,
            Command<JdaCommandSource> command
    ) {
        Node<JdaCommandSource> root = command.tree().rootNode();
        Node<JdaCommandSource> attachedTo = sub.tree().rootNode().getParent();
        List<Argument<JdaCommandSource>> arguments = new ArrayList<>();
        for (Node<JdaCommandSource> node = attachedTo; node != root; node = node.getParent()) {
            if (node == null) {
                return List.of(); // The subcommand was attached to yet another command later.
            }
            arguments.addAll(0, node.getOptionalArguments());
            arguments.add(0, node.getMainArgument());
        }
        return isOnAPathwayOf(command, attachedTo) ? arguments : List.of();
    }

    /** The full name of the slash command that runs the pathway, such as {@code "ticket staff add"}. */
    static String fullNameOf(CommandPathway<JdaCommandSource> pathway) {
        List<String> names = new ArrayList<>();
        splitLiterals(pathway.getArguments(), names, new ArrayList<>());
        Command<JdaCommandSource> command = pathway.getOwningCommand();
        for (; command.hasParent(); command = command.getParent()) {
            List<String> path = new ArrayList<>();
            splitLiterals(argumentsBefore(command, command.getParent()), path, new ArrayList<>());
            path.add(command.getName());
            names.addAll(0, path);
        }
        names.add(0, command.getName());
        return JdaTextInvocation.slashStyle(names);
    }

    private static boolean isOnAPathwayOf(Command<JdaCommandSource> command, Node<JdaCommandSource> node) {
        return node.getTerminalPathways().stream()
                       .anyMatch(pathway -> command.getDedicatedPathways().stream().anyMatch(own -> own == pathway))
                       || node.getChildren().stream().anyMatch(child -> isOnAPathwayOf(command, child));
    }

    private static OptionType mapOptionType(Class<?> raw) {
        if (raw == null) {
            return OptionType.STRING;
        }

        if (String.class.isAssignableFrom(raw)) {
            return OptionType.STRING;
        } else if (Boolean.class.isAssignableFrom(raw) || raw == boolean.class) {
            return OptionType.BOOLEAN;
        } else if (Number.class.isAssignableFrom(raw) || raw.isPrimitive() && raw != char.class) {
            if (raw == Double.class || raw == double.class || raw == Float.class || raw == float.class) {
                return OptionType.NUMBER;
            }
            // Discord's decimals are doubles: 2.50 would arrive as 2.5, and long ones would be rounded.
            return raw == BigDecimal.class ? OptionType.STRING : OptionType.INTEGER;
        } else if (User.class.isAssignableFrom(raw) || Member.class.isAssignableFrom(raw)) {
            return OptionType.USER;
        } else if (Role.class.isAssignableFrom(raw)) {
            return OptionType.ROLE;
        } else if (GuildChannel.class.isAssignableFrom(raw)) {
            return OptionType.CHANNEL;
        }
        return OptionType.STRING;
    }

    private static List<ChannelType> mapChannelTypes(Class<?> raw) {
        if (raw == null || !GuildChannel.class.isAssignableFrom(raw)) {
            return List.of();
        }

        if (Category.class.isAssignableFrom(raw)) {
            return List.of(ChannelType.CATEGORY);
        }
        if (TextChannel.class.isAssignableFrom(raw)) {
            return List.of(ChannelType.TEXT);
        }
        if (VoiceChannel.class.isAssignableFrom(raw)) {
            return List.of(ChannelType.VOICE);
        }
        return List.of();
    }

    /**
     * @param path             the names of the subcommands that lead to the usage
     * @param hasLiterals      whether the pathway itself holds some of these names
     * @param repliesPrivately whether its answers are only for the member
     */
    private record UsagePath(
            List<String> path,
            List<Argument<JdaCommandSource>> parameters,
            List<FlagArgument<JdaCommandSource>> flags,
            String description,
            boolean hasLiterals,
            boolean repliesPrivately
    ) {
    }

    private static final class OptionSpec {

        private final String name;
        private OptionType type;
        private String description;
        private boolean required;
        private List<ChannelType> channelTypes;
        private OptionLimits limits;

        private OptionSpec(
                String name,
                OptionType type,
                String description,
                boolean required,
                List<ChannelType> channelTypes,
                OptionLimits limits
        ) {
            this.name = name;
            this.type = type;
            this.description = description;
            this.required = required;
            this.channelTypes = channelTypes;
            this.limits = limits;
        }

        static OptionSpec from(
                String name,
                Argument<JdaCommandSource> parameter,
                OptionType type,
                List<ChannelType> channelTypes,
                OptionLimits limits
        ) {
            return new OptionSpec(
                    name,
                    type,
                    parameter.getDescription().getValueOrElse("N/A"),
                    !parameter.isOptional(),
                    channelTypes,
                    limits
            );
        }

        /**
         * Flags are always optional in slash terms — a discord user toggles
         * them by including the option, omitting it leaves the flag's
         * Imperat-side default in effect.
         */
        static OptionSpec flagOption(
                String name,
                FlagArgument<JdaCommandSource> flag,
                OptionType type,
                List<ChannelType> channelTypes,
                OptionLimits limits
        ) {
            return new OptionSpec(
                    name,
                    type,
                    flag.getDescription().getValueOrElse("N/A"),
                    false,
                    channelTypes,
                    limits
            );
        }

        void merge(
                Argument<JdaCommandSource> parameter,
                OptionType resolvedType,
                List<ChannelType> otherChannelTypes,
                OptionLimits otherLimits
        ) {
            mergeInput(resolvedType, otherChannelTypes, otherLimits);
            description = description == null || description.isEmpty()
                                  ? parameter.getDescription().getValueOrElse("N/A")
                                  : description;
            required = required && !parameter.isOptional();
        }

        /** Whatever one of the usages accepts has to stay possible. */
        void mergeInput(OptionType resolvedType, List<ChannelType> otherChannelTypes, OptionLimits otherLimits) {
            type = compatibleType(type, resolvedType);
            if (!channelTypes.equals(otherChannelTypes)) {
                channelTypes = List.of();
            }
            mergeLimits(otherLimits);
        }

        void mergeLimits(OptionLimits otherLimits) {
            limits = limits.or(otherLimits);
        }

        void markOptional() {
            required = false;
        }

        OptionType type() {
            return type;
        }

        String name() {
            return name;
        }

        String description() {
            return description == null ? "N/A" : description;
        }

        boolean required() {
            return required;
        }

        List<ChannelType> channelTypes() {
            return channelTypes;
        }

        OptionLimits limits() {
            return limits;
        }

        private OptionType compatibleType(OptionType first, OptionType other) {
            if (first == other) {
                return first;
            }
            return OptionType.STRING;
        }
    }

    private record OptionsBuild(
            List<OptionData> options,
            List<String> invocationOrder,
            Map<String, FlagArgument<JdaCommandSource>> flags,
            Map<String, OptionLimits> limits
    ) {

        Invocation invocation(List<String> path) {
            return new Invocation(List.copyOf(path), invocationOrder, flags, limits);
        }
    }

    /** @param privatePaths the paths that reply privately, which are those with at least one usage that does */
    record SlashMapping(
            String commandName,
            SlashCommandData commandData,
            Map<InvocationKey, Invocation> invocations,
            Set<List<String>> privatePaths
    ) {

        Invocation invocationFor(String group, String subcommand) {
            return invocations.get(new InvocationKey(group, subcommand));
        }

        boolean repliesPrivately(Invocation invocation) {
            return privatePaths.contains(invocation.path());
        }
    }

    record InvocationKey(String group, String subcommand) {

    }

    /**
     * What one slash invocation runs and which options it can carry.
     *
     * @param path   the real names of the subcommands, which Discord may show joined with hyphens
     * @param flags  the options that only ever stand for a flag, keyed by option name
     * @param limits what the options accept, keyed by option name
     */
    record Invocation(
            List<String> path,
            List<String> optionOrder,
            Map<String, FlagArgument<JdaCommandSource>> flags,
            Map<String, OptionLimits> limits
    ) {

    }

    private final class UsageBucket {

        private final Map<String, OptionSpec> options = new LinkedHashMap<>();
        private final Map<String, FlagArgument<JdaCommandSource>> flagOptions = new LinkedHashMap<>();
        private String description = "";
        private boolean newOptionsAreOptional;

        void setDescriptionIfAbsent(String description) {
            if (this.description == null || this.description.isEmpty()) {
                this.description = description;
            }
        }

        void includeUsage(List<Argument<JdaCommandSource>> parameters) {
            Set<String> seen = new LinkedHashSet<>();
            for (Argument<JdaCommandSource> parameter : parameters) {
                String optionName = parameter.getName().toLowerCase();
                flagOptions.remove(optionName);
                OptionLimits limits = OptionLimits.of(parameter, parameter.type());
                Class<?> optionClass = optionClass(parameter.type(), limits);
                OptionType type = limits.typeFor(mapOptionType(optionClass));
                List<ChannelType> channelTypes = mapChannelTypes(optionClass);
                options.compute(optionName, (key, existing) -> {
                    if (existing == null) {
                        OptionSpec added = OptionSpec.from(
                                optionName,
                                parameter,
                                type,
                                channelTypes,
                                limits
                        );
                        if (newOptionsAreOptional) {
                            added.markOptional();
                        }
                        return added;
                    }
                    existing.merge(parameter, type, channelTypes, limits);
                    return existing;
                });
                seen.add(optionName);
            }

            for (OptionSpec spec : options.values()) {
                if (!seen.contains(spec.name())) {
                    spec.markOptional();
                }
            }
        }

        /**
         * From now on, an option that the usages so far do not have is optional, so that they stay runnable.
         * Only pathways with literals ask for this. Of overloaded {@code @Execute} methods, a later one still
         * adds its options as they are declared.
         */
        void makeNewOptionsOptional() {
            newOptionsAreOptional = true;
        }

        /**
         * Includes the flags belonging to this usage. Each flag is registered
         * as an always-optional option (Discord has no concept of positional
         * flags — toggling the option on with a value substitutes for the
         * `--flagName value` form on Imperat's text side). De-duped by
         * canonical name so multiple pathways referencing the same flag don't
         * stack.
         */
        void includeFlags(List<FlagArgument<JdaCommandSource>> flags) {
            for (FlagArgument<JdaCommandSource> flag : flags) {
                String optionName = flag.getName().toLowerCase(Locale.ROOT);
                OptionLimits limits = OptionLimits.NONE;
                OptionType type = OptionType.BOOLEAN; // for a switch
                List<ChannelType> channelTypes = List.of();
                if (!flag.isSwitch()) {
                    limits = OptionLimits.of(flag, flag.flagData().inputType());
                    Class<?> optionClass = optionClass(flag.flagData().inputType(), limits);
                    type = limits.typeFor(mapOptionType(optionClass));
                    channelTypes = mapChannelTypes(optionClass);
                }

                OptionSpec existing = options.get(optionName);
                if (existing == null) {
                    flagOptions.put(optionName, flag);
                    options.put(optionName, OptionSpec.flagOption(optionName, flag, type, channelTypes, limits));
                } else if (flag.isSwitch() || isSwitch(optionName)) {
                    existing.mergeLimits(limits); // A switch is read as true or false, so the first type stays.
                } else {
                    existing.mergeInput(type, channelTypes, limits);
                }
            }
        }

        private boolean isSwitch(String optionName) {
            FlagArgument<JdaCommandSource> flag = flagOptions.get(optionName);
            return flag != null && flag.isSwitch();
        }

        OptionsBuild toOptions(int maxLength) {
            List<OptionData> required = new ArrayList<>();
            List<OptionData> optional = new ArrayList<>();
            List<String> invocationOrder = new ArrayList<>(options.size());
            Map<String, OptionLimits> limits = new LinkedHashMap<>();

            for (OptionSpec spec : options.values()) {
                invocationOrder.add(spec.name());
                OptionData option = new OptionData(spec.type(), spec.name(), spec.description(), spec.required());
                if (!spec.channelTypes().isEmpty()) {
                    option.setChannelTypes(spec.channelTypes().toArray(ChannelType[]::new));
                }
                spec.limits().applyTo(option, maxLength);
                limits.put(spec.name(), spec.limits());
                if (spec.required()) {
                    required.add(option);
                } else {
                    optional.add(option);
                }
            }

            required.addAll(optional);
            return new OptionsBuild(required, invocationOrder, Map.copyOf(flagOptions), Map.copyOf(limits));
        }

        String description() {
            return description == null ? "" : description;
        }
    }
}