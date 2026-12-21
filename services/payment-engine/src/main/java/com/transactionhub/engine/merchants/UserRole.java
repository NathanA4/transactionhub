package com.transactionhub.engine.merchants;

import static com.transactionhub.engine.merchants.Permission.MERCHANT_UPDATE;
import static com.transactionhub.engine.merchants.Permission.PAYMENTS_CREATE;
import static com.transactionhub.engine.merchants.Permission.PAYMENTS_READ;
import static com.transactionhub.engine.merchants.Permission.USERS_MANAGE;
import static com.transactionhub.engine.merchants.Permission.USERS_READ;

import java.util.Set;

/** What a user may do within their own merchant. */
public enum UserRole {
    OWNER(MERCHANT_UPDATE, USERS_READ, USERS_MANAGE, PAYMENTS_READ, PAYMENTS_CREATE),
    ADMIN(MERCHANT_UPDATE, USERS_READ, PAYMENTS_READ, PAYMENTS_CREATE),
    DEVELOPER(USERS_READ, PAYMENTS_READ, PAYMENTS_CREATE),
    VIEWER(PAYMENTS_READ);

    private final Set<Permission> permissions;

    UserRole(Permission... permissions) {
        this.permissions = Set.of(permissions);
    }

    public Set<Permission> permissions() {
        return permissions;
    }
}
