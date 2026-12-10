
package com.fincore.api.config;

import java.util.UUID;

public final class SystemActorIdentity {

    public static final UUID ID =
            UUID.fromString(
                    "00000000-0000-4000-8000-000000000001"
            );

    public static final String ROLE =
            "SYSTEM";

    public static final String EMAIL =
            "loan-expiration@system.fincore.invalid";

    private SystemActorIdentity() {
    }

    public static boolean isSystemAccount(
            UUID accountId,
            String role) {

        return ID.equals(accountId)
                || ROLE.equals(role);
    }
}
