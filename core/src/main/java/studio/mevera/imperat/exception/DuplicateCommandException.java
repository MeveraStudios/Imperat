package studio.mevera.imperat.exception;

/**
 * Thrown when a command claims a name, alias or shortcut that a different command already owns.
 * Unregister the owner first to replace it.
 */
public final class DuplicateCommandException extends IllegalStateException {

    public DuplicateCommandException(String label, String commandName, String ownerName) {
        super("Cannot register command '" + commandName + "': the label '" + label
                      + "' is already owned by command '" + ownerName + "'");
    }
}
