package studio.mevera.imperat.permissions;

import org.jetbrains.annotations.NotNull;

/**
 * Represents an entity that can hold a permission.
 * This interface allows getting and setting a permission string.
 */
public interface PermissionHolder {

    @NotNull PermissionsData getPermissionsData();

    void setPermissionData(@NotNull PermissionsData permission);

    /**
     * The permission to hand to a platform that only understands a single name, or {@code null} when
     * no single name stands for the requirement.
     *
     * @see CommandPermissionCondition#requiredPermission()
     */
    default String getPrimaryPermission() {
        return getPermissionsData().getCondition().requiredPermission().orElse(null);
    }
}
