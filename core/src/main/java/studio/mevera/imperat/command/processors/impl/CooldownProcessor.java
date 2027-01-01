package studio.mevera.imperat.command.processors.impl;

import studio.mevera.imperat.command.cooldown.CooldownRecord;
import studio.mevera.imperat.command.processors.CommandPostProcessor;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.responses.ResponseKey;

import java.time.Duration;
import java.time.Instant;

public final class CooldownProcessor<S extends CommandSource> implements CommandPostProcessor<S> {

    CooldownProcessor() {

    }

    /**
     * Processes context BEFORE the resolving operation.
     *
     * @param context the context
     * @throws CommandException the exception to throw if something happens
     */
    @Override
    public void process(
            ExecutionContext<S> context
    ) throws CommandException {
        var source = context.source();
        var pathway = context.getDetectedPathway();
        var handler = pathway.getCooldownHandler();
        var cooldown = handler.getUsageCooldown().orElse(null);

        // Sources that bypass the cooldown still have their last execution recorded.
        if (cooldown == null || canBypass(context, cooldown)) {
            handler.registerExecutionMoment(source);
            return;
        }

        var blocking = handler.tryAcquire(source);
        if (blocking.isPresent()) {
            throw stillCoolingDown(cooldown, blocking.get());
        }
    }

    /**
     * Fails like {@link #process} if the source has to wait, but does not start a cooldown.
     *
     * @param context the context
     * @throws CommandException the response for a source that has to wait
     */
    static <S extends CommandSource> void rejectDuringCooldown(ExecutionContext<S> context) throws CommandException {
        var handler = context.getDetectedPathway().getCooldownHandler();
        var cooldown = handler.getUsageCooldown().orElse(null);
        if (cooldown == null || canBypass(context, cooldown) || !handler.hasCooldown(context.source())) {
            return;
        }
        var blocking = handler.getLastTimeExecuted(context.source());
        if (blocking.isPresent()) {
            throw stillCoolingDown(cooldown, blocking.get());
        }
    }

    private static ResponseException stillCoolingDown(CooldownRecord cooldown, Instant lastTimeExecuted) {
        var cooldownDuration = cooldown.toDuration();
        var remaining = cooldownDuration.minus(Duration.between(lastTimeExecuted, Instant.now()));
        var remainingDuration = remaining.isNegative() ? Duration.ZERO : remaining;

        return ResponseException.of(ResponseKey.COOLDOWN)
                      .withPlaceholder("seconds", String.valueOf(remainingDuration.toSeconds()))
                      .withPlaceholder("remaining_duration", remainingDuration.toString())
                      .withPlaceholder("cooldown_duration", cooldownDuration.toString())
                      .withPlaceholder("last_executed", lastTimeExecuted.toString());
    }

    private static <S extends CommandSource> boolean canBypass(ExecutionContext<S> context, CooldownRecord cooldown) {
        String permission = cooldown.permission();
        return permission != null
                       && !permission.isEmpty()
                       && context.imperatConfig().getPermissionChecker().hasPermission(context.source(), permission);
    }

}
