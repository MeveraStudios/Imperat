package studio.mevera.imperat.command.processors.impl;

import studio.mevera.imperat.command.CommandExecution;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.Confirmation;
import studio.mevera.imperat.command.processors.CommandPostProcessor;
import studio.mevera.imperat.command.processors.impl.PendingConfirmations.Invocation;
import studio.mevera.imperat.command.tree.HandlerAccess;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.util.UsageFormatting;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

/** Stops a command with a {@link Confirmation} until its source has entered it again. */
final class ConfirmationProcessor<S extends CommandSource> implements CommandPostProcessor<S> {

    private final PendingConfirmations pending = new PendingConfirmations(Clock.systemUTC());

    @Override
    public void process(ExecutionContext<S> context) throws CommandException {
        CommandPathway<S> pathway = context.getDetectedPathway();
        Confirmation confirmation = pathway.getConfirmation();
        if (confirmation == null || !canRun(pathway, context) || canBypass(context, confirmation)) {
            return;
        }
        // Nobody should have to confirm a command only to read that it is too early for it.
        CooldownProcessor.rejectDuringCooldown(context);

        if (!pending.confirm(Invocation.of(context), confirmation.timeLimit())) {
            throw confirmationRequired(context, confirmation.timeLimit());
        }
    }

    /** Without a handler nothing happens, and a handler that does not take the kind of source fails with its own message. */
    private boolean canRun(CommandPathway<S> pathway, ExecutionContext<S> context) {
        return pathway.getExecution() != CommandExecution.<S>empty()
                       && HandlerAccess.of(context.imperatConfig(), List.of(pathway)).isOpenTo(context.source());
    }

    private boolean canBypass(ExecutionContext<S> context, Confirmation confirmation) {
        String permission = confirmation.permission();
        return permission != null
                       && !permission.isEmpty()
                       && context.imperatConfig().getPermissionChecker().hasPermission(context.source(), permission);
    }

    private ResponseException confirmationRequired(ExecutionContext<S> context, Duration timeLimit) {
        var arguments = context.arguments();
        String commandLine = UsageFormatting.formatInput(
                context.imperatConfig().commandPrefix(),
                context.getRootCommandLabelUsed(),
                arguments.textAsTyped(0, arguments.size())
        );
        return ResponseException.of(ResponseKey.CONFIRMATION_REQUIRED)
                       .withPlaceholder("command_line", commandLine)
                       .withPlaceholder("seconds", String.valueOf(Math.max(1, timeLimit.toSeconds())));
    }
}
