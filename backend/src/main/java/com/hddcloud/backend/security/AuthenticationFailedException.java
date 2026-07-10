package com.hddcloud.backend.security;

/**
 * Thrown for any login failure - bad username, bad password, or an active lockout - and
 * always mapped to the same 401 response. Deliberately not distinguished at the HTTP layer:
 * telling a client *why* a login failed (e.g. "this account is locked") leaks information
 * useful to an attacker.
 */
public class AuthenticationFailedException extends RuntimeException {

    public AuthenticationFailedException() {
        super("Authentication failed");
    }
}
