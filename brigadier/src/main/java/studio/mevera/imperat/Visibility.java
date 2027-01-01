package studio.mevera.imperat;

import studio.mevera.imperat.command.tree.HandlerAccess;
import studio.mevera.imperat.permissions.PermissionHolder;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;

/**
 * Who may use a node, as its requirement. Unlike any other predicate it can tell, before there is a player to ask about,
 * whether another node is visible to everyone who can see this one.
 *
 * <p>The answers only go by the permissions and the types of the sources, so they are cautious: what cannot be proven is
 * not claimed.</p>
 *
 * <p>They are final once the tree is built. If a permission changes afterwards, {@link #test} knows, but which node asks the
 * server stays as it was until the command is registered again.</p>
 */
final class Visibility implements Predicate<Object> {

    private final Predicate<Object> requirement;
    /** Everyone who passes the requirement passes at least one of these. */
    private final List<Way> ways;
    /** Nobody who passes the requirement of one of these sees the node. */
    private final List<Visibility> hiddenBy;

    /**
     * One way to pass the requirement.
     *
     * @param permissions what a source needs all the permissions of
     * @param handlers    what has to be open to the source besides, see {@link HandlerAccess#isOpenTo}
     */
    record Way(List<PermissionHolder> permissions, HandlerAccess<?> handlers) {

        /** Whether it is certain that everyone who passes this also passes {@code other}. */
        private boolean leadsTo(Way other) {
            return other.permissions.stream().allMatch(needed -> isForEveryone(needed) || isGranted(needed))
                           && other.handlers.includesSendersOf(handlers);
        }

        private boolean isGranted(PermissionHolder needed) {
            return permissions.stream().anyMatch(known -> includes(known, needed));
        }
    }

    /**
     * @param ways     the ways to pass {@code requirement}. Each of them is enough, unless one of {@code hiddenBy} is passed.
     * @param hiddenBy the nodes that hide this one from everyone who sees them
     */
    Visibility(Predicate<Object> requirement, List<Way> ways, List<Visibility> hiddenBy) {
        this.requirement = requirement;
        this.ways = List.copyOf(ways);
        this.hiddenBy = List.copyOf(hiddenBy);
    }

    @Override
    public boolean test(Object source) {
        return requirement.test(source);
    }

    /** Nodes with this requirement are joined when they have the same name, see {@link NodeLinker}. */
    @Override
    public Predicate<Object> or(Predicate<? super Object> other) {
        Predicate<Object> either = Predicate.super.or(other);
        if (!(other instanceof Visibility second) || !hiddenBy.isEmpty() || !second.hiddenBy.isEmpty()) {
            return either;
        }
        List<Way> allWays = new ArrayList<>(ways);
        allWays.addAll(second.ways);
        return new Visibility(either, allWays, List.of());
    }

    /** Who passes both, or {@code first} itself if it is certain that this is everyone who passes it. */
    static <T> Predicate<T> both(Predicate<T> first, Predicate<T> second) {
        if (first == second || implies(first, List.of(second))) {
            return first;
        }
        if (!(first instanceof Visibility visibility) || !(second instanceof Visibility other)) {
            return first.and(second);
        }
        List<Way> ways = new ArrayList<>();
        for (Way way : visibility.ways) {
            for (Way otherWay : other.ways) {
                List<PermissionHolder> permissions = new ArrayList<>(way.permissions);
                permissions.addAll(otherWay.permissions);
                // To claim less than both handlers together is only more cautious.
                ways.add(new Way(permissions, way.handlers));
            }
        }
        List<Visibility> hiddenBy = new ArrayList<>(visibility.hiddenBy);
        hiddenBy.addAll(other.hiddenBy);
        @SuppressWarnings("unchecked")
        Predicate<T> both = (Predicate<T>) new Visibility(visibility.requirement.and(other.requirement), ways, hiddenBy);
        return both;
    }

    /** Whether it is certain that everyone who passes {@code requirement} also passes one of {@code others}. */
    static boolean implies(Predicate<?> requirement, Collection<? extends Predicate<?>> others) {
        return requirement instanceof Visibility visibility && visibility.ways.stream().allMatch(
                way -> others.stream().anyMatch(other -> other instanceof Visibility alternative && alternative.isOpenTo(way)));
    }

    /** Whether it is certain that nobody passes both requirements. */
    static boolean excludeEachOther(Predicate<?> first, Predicate<?> second) {
        return isHiddenBy(first, second) || isHiddenBy(second, first);
    }

    private static boolean isHiddenBy(Predicate<?> requirement, Predicate<?> other) {
        return requirement instanceof Visibility visibility && implies(other, visibility.hiddenBy);
    }

    private boolean isOpenTo(Way taken) {
        return hiddenBy.isEmpty() && ways.stream().anyMatch(taken::leadsTo);
    }

    private static boolean includes(PermissionHolder known, PermissionHolder needed) {
        return known == needed || known.getPermissionsData().getCondition().requires(needed.getPermissionsData().getCondition());
    }

    private static boolean isForEveryone(PermissionHolder holder) {
        return holder.getPermissionsData().isEmpty();
    }
}
