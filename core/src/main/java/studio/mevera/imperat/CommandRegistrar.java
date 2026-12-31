package studio.mevera.imperat;

import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.exception.AmbiguousCommandException;
import studio.mevera.imperat.exception.DuplicateCommandException;
import studio.mevera.imperat.exception.InvalidCommandClassException;
import studio.mevera.imperat.exception.UnknownDependencyException;

import java.util.Collection;

public sealed interface CommandRegistrar<S extends CommandSource> permits Imperat {

    /**
     * Registering a command into the global registry,
     * it will check for ambiguity with other commands and their tree before registering,
     * if an ambiguity is detected it will throw an {@link AmbiguousCommandException}
     *
     * @param command the command to register
     */
    void registerSimpleCommand(Command<S> command);

    /**
     * Registers some commands into the dispatcher
     *
     * @param commands the commands to register
     */
    @SuppressWarnings("all")
    default void registerCommands(Command<S>... commands) {
        for (final var command : commands) {
            this.registerSimpleCommand(command);
        }
    }

    /**
     * Registers a command class built by the
     * annotations using a parser
     *
     * <p>A class that cannot be registered completely is not registered at all: none of its commands,
     * aliases and shortcuts is left behind, and the commands registered before it stay as they were.
     * A class without any command annotation is not an error, there is just nothing to register.</p>
     *
     * @param command the annotated command instance to parse
     * @throws InvalidCommandClassException if a part of the class cannot be turned into a command. The
     *         message names the class, the method, the parameter and the reason. Before 4.5.0 this was
     *         only logged, and the command was missing.
     * @throws IllegalArgumentException if a command name contains a space, or a {@code @Dependency} field
     *         is final
     * @throws UnknownDependencyException if an instance of the class, of a nested or external class, or
     *         of a dependency cannot be created
     * @throws DuplicateCommandException if another command already owns one of its names
     * @throws AmbiguousCommandException if pathways of a command cannot be told apart
     */
    void registerCommand(Class<?> command);

    /**
     * Registers some commands into the dispatcher
     * annotations using a parser
     *
     * <p>Stops at the first class that cannot be registered, and throws what
     * {@link #registerCommand(Class)} throws for it. The classes before it stay registered, the ones
     * after it are not registered.</p>
     *
     * @param commands the commands to register
     * @throws InvalidCommandClassException if a part of a class cannot be turned into a command
     */

    default void registerCommands(Class<?>... commands) {
        for (final var command : commands) {
            this.registerCommand(command);
        }
    }

    /**
     * Registers a command instance built by the
     * annotations using a parser
     *
     * <p>Fails like {@link #registerCommand(Class)}, and leaves nothing behind either.</p>
     *
     * @param commandInstance the annotated command instance to parse
     * @throws InvalidCommandClassException if a part of its class cannot be turned into a command
     */
    void registerCommand(Object commandInstance);

    /**
     * Registers some command instances built by the
     * annotations using a parser
     *
     * <p>Stops at the first instance that cannot be registered, and throws what
     * {@link #registerCommand(Object)} throws for it. The instances before it stay registered, the ones
     * after it are not registered.</p>
     *
     * @param commandInstances the annotated command instances to parse
     * @throws InvalidCommandClassException if a part of a class cannot be turned into a command
     */
    default void registerCommands(Object... commandInstances) {
        for (var obj : commandInstances) {
            registerCommand(obj);
        }
    }

    /**
     * Unregisters a command from the internal registry
     *
     * @param name the name of the command to unregister
     */
    void unregisterCommand(String name);

    /**
     * Unregisters all commands from the internal registry
     */
    void unregisterAllCommands();

    /**
     * @param name the name/alias of the command
     * @return fetches {@link Command} with specific name
     */
    @Nullable
    Command<S> getCommand(final String name);

    /**
     * @param parameter the parameter
     * @return the command from the parameter's name
     */
    default @Nullable Command<S> getCommand(final Argument<S> parameter) {
        return getCommand(parameter.getName());
    }

    /**
     * @param owningCommand the command owning this sub-command
     * @param name          the name of the subcommand you're looking for
     * @return the subcommand of a command
     */
    @Nullable
    Command<S> getSubCommand(final String owningCommand, final String name);

    /**
     * Gets all registered commands
     *
     * @return the registered commands
     */
    Collection<? extends Command<S>> getRegisteredCommands();

}
