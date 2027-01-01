package studio.mevera.imperat;

import studio.mevera.imperat.command.tree.projection.ProjectedNode;
import studio.mevera.imperat.context.CommandSource;

/**
 * A place in a command where the arguments, subcommands and flags of {@code scope} may follow.
 *
 * @param nextOptional the index of the optional argument that may follow here, which is past the last one if all of
 *                     them are typed
 */
record ScopePosition<S extends CommandSource>(ProjectedNode<S> scope, int nextOptional) {
}
