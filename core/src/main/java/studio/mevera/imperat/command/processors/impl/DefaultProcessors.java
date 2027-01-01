package studio.mevera.imperat.command.processors.impl;

import studio.mevera.imperat.command.processors.CommandPostProcessor;
import studio.mevera.imperat.context.CommandSource;

public final class DefaultProcessors {

    public static <S extends CommandSource> CooldownProcessor<S> cooldownProcessor() {
        return new CooldownProcessor<>();
    }

    /**
     * @return a processor that asks the sources of commands with a
     *         {@link studio.mevera.imperat.command.Confirmation Confirmation}, and keeps whom it has asked. Imperat
     *         already runs one: with a second one, they would be asked twice
     * @since 4.5.0
     */
    public static <S extends CommandSource> CommandPostProcessor<S> confirmationProcessor() {
        return new ConfirmationProcessor<>();
    }

}
