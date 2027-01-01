package studio.mevera.imperat.responses;

public interface JdaResponseKey extends ResponseKey {

    JdaResponseKey UNKNOWN_USER = () -> "args.parsing.unknown_user";

    JdaResponseKey UNKNOWN_ROLE = () -> "args.parsing.unknown_role";

    JdaResponseKey UNKNOWN_MEMBER = () -> "args.parsing.unknown_member";

    /**
     * The member ran a slash command without the permission for it. For its subcommands and for text commands it is
     * {@link ResponseKey#PERMISSION_DENIED}.
     *
     * @since 4.5.0
     */
    JdaResponseKey NO_PERMISSION = () -> "command.no-permission";

    /**
     * The command needs a member of a server but ran in a private chat.
     *
     * @since 4.5.0
     */
    JdaResponseKey ONLY_GUILD = () -> "commands.conditions.only-guild";

    /**
     * The command needs a slash command but ran as a text command.
     *
     * @since 4.5.0
     */
    JdaResponseKey ONLY_SLASH_COMMAND = () -> "commands.conditions.only-slash-command";

    /**
     * The command needs a text command but ran as a slash command.
     *
     * @since 4.5.0
     */
    JdaResponseKey ONLY_TEXT_COMMAND = () -> "commands.conditions.only-text-command";

}
