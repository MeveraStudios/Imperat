package studio.mevera.imperat;

import com.mojang.brigadier.tree.CommandNode;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * Node requirement that passes when any of its alternatives passes.
 *
 * <p>Brigadier merges sibling nodes that share a name and keeps only the first node's
 * requirement, which would hide every later overload from sources that are permitted to use it
 * alone. {@link #widen} carries the later node's alternatives over before that merge happens.</p>
 */
final class BrigadierRequirement<BS> implements Predicate<BS> {

    private final List<Predicate<? super BS>> alternatives = new CopyOnWriteArrayList<>();

    BrigadierRequirement(Predicate<? super BS> requirement) {
        this.alternatives.add(requirement);
    }

    @Override
    public boolean test(BS source) {
        for (Predicate<? super BS> alternative : alternatives) {
            if (alternative.test(source)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Makes {@code kept}, and every descendant Brigadier is about to merge with a descendant of
     * {@code merged}, also accept the sources {@code merged} accepts.
     */
    static <BS> void widen(CommandNode<BS> kept, CommandNode<BS> merged) {
        if (kept == merged) {
            return;
        }
        if (kept.getRequirement() instanceof BrigadierRequirement<BS> target
                    && merged.getRequirement() instanceof BrigadierRequirement<BS> source) {
            for (Predicate<? super BS> alternative : source.alternatives) {
                if (!target.alternatives.contains(alternative)) {
                    target.alternatives.add(alternative);
                }
            }
        }
        for (CommandNode<BS> child : merged.getChildren()) {
            CommandNode<BS> existing = kept.getChild(child.getName());
            if (existing != null) {
                widen(existing, child);
            }
        }
    }
}
