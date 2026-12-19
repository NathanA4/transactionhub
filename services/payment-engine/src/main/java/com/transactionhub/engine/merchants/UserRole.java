package com.transactionhub.engine.merchants;

import static com.transactionhub.engine.merchants.Permission.MERCHANT_UPDATE;
import static com.transactionhub.engine.merchants.Permission.USERS_MANAGE;
import static com.transactionhub.engine.merchants.Permission.USERS_READ;

import java.util.Set;

/** What a user may do within their own merchant. */
public enum UserRole {
    OWNER(MERCHANT_UPDATE, USERS_READ, USERS_MANAGE),
    ADMIN(MERCHANT_UPDATE, USERS_READ),
    DEVELOPER(USERS_READ),
    VIEWER;

    private final Set<Permission> permissions;

    UserRole(Permission... permissions) {
        this.permissions = Set.of(permissions);
    }

    public Set<Permission> permissions() {
        return permissions;
    }
}
