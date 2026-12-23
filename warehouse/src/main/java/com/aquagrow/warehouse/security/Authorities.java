package com.aquagrow.warehouse.security;

/** Authorities that are not Keycloak roles. */
public final class Authorities {

    /** The token was issued to the api's service client. Never granted from a role claim. */
    public static final String SERVICE_ACCOUNT = "SERVICE_ACCOUNT";

    private Authorities() {
    }
}
