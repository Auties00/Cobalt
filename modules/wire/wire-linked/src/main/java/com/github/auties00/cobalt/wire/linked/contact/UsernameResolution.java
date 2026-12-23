package com.github.auties00.cobalt.wire.linked.contact;

import com.github.auties00.cobalt.wire.core.jid.Jid;

import java.util.Objects;

/**
 * Describes the outcome of looking up an account by username.
 *
 * <p>An account owner can protect their username with a key. The server then reports that the username exists but
 * keeps the account address back until the lookup is repeated with the right key.
 *
 * @see Found
 * @see KeyRequired
 * @see NotFound
 */
public sealed interface UsernameResolution {
    /**
     * Reports that the username belongs to an account and that its address is known.
     *
     * @param jid      the address of the account, which is its LID
     * @param username the username as the server spells it, or {@code null} when the server omitted it
     */
    record Found(Jid jid, String username) implements UsernameResolution {
        /**
         * Constructs a successful outcome.
         *
         * @throws NullPointerException if {@code jid} is {@code null}
         */
        public Found {
            Objects.requireNonNull(jid, "jid cannot be null");
        }
    }

    /**
     * Reports that the username exists but is protected by a key that was missing or wrong.
     *
     * @param username the username as the server spells it, or {@code null} when the server omitted it
     */
    record KeyRequired(String username) implements UsernameResolution {

    }

    /**
     * Reports that no account uses the username.
     */
    record NotFound() implements UsernameResolution {

    }
}
