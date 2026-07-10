package com.hddcloud.backend.security;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * One-off CLI to generate a bcrypt hash for {@code AUTH_PASSWORD_HASH}. Not a Spring bean and
 * not wired into the app - run it directly, see scripts/setup-auth.md:
 * {@code mvn compile exec:java -Dexec.mainClass=com.hddcloud.backend.security.PasswordHashCli -Dexec.args="<password>"}
 */
public final class PasswordHashCli {

    private PasswordHashCli() {
    }

    public static void main(String[] args) {
        if (args.length != 1) {
            System.err.println("Usage: PasswordHashCli <password>");
            System.exit(1);
        }
        System.out.println(new BCryptPasswordEncoder().encode(args[0]));
    }
}
