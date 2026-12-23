package com.github.auties00.cobalt.exception.linked;

import com.github.auties00.cobalt.client.linked.WhatsAppLinkedClientErrorResult;

/**
 * Sealed root for the limits the server applies to username lookups that carry a username key.
 *
 * <p>The server counts key attempts twice: once for the account that asks and once for the account being looked up.
 * The nested subtypes say which of the two limits was reached. Both failures are local to one lookup and leave the
 * session running.
 *
 * @apiNote
 * Wait before retrying in both cases. When {@link TargetRateLimited} is raised, lookups of other usernames still work.
 *
 * @see RequesterRateLimited
 * @see TargetRateLimited
 */
public abstract sealed class WhatsAppUsernameLookupException
        extends WhatsAppLinkedException
        permits WhatsAppUsernameLookupException.RequesterRateLimited,
                WhatsAppUsernameLookupException.TargetRateLimited {

    /**
     * The error code reported by the server.
     */
    private final int errorCode;

    /**
     * Constructs a new username lookup exception.
     *
     * @param message   the detail message, which never contains the username key
     * @param errorCode the error code reported by the server
     */
    protected WhatsAppUsernameLookupException(String message, int errorCode) {
        super(message);
        this.errorCode = errorCode;
    }

    /**
     * Returns the error code reported by the server.
     *
     * @return the error code
     */
    public final int errorCode() {
        return errorCode;
    }

    /**
     * {@inheritDoc}
     *
     * @implNote
     * This implementation always returns {@link WhatsAppLinkedClientErrorResult#DISCARD}: a rejected lookup never
     * invalidates the session.
     */
    @Override
    public final WhatsAppLinkedClientErrorResult toErrorResult() {
        return WhatsAppLinkedClientErrorResult.DISCARD;
    }

    /**
     * Thrown when this account made too many lookups with a username key.
     */
    public static final class RequesterRateLimited extends WhatsAppUsernameLookupException {
        /**
         * The error code the server uses for this failure.
         */
        public static final int ERROR_CODE = 42901;

        /**
         * Constructs a new exception for a limit reached by this account.
         */
        public RequesterRateLimited() {
            super("This account made too many username key attempts", ERROR_CODE);
        }
    }

    /**
     * Thrown when the account being looked up received too many lookups with a username key.
     */
    public static final class TargetRateLimited extends WhatsAppUsernameLookupException {
        /**
         * The error code the server uses for this failure.
         */
        public static final int ERROR_CODE = 42902;

        /**
         * Constructs a new exception for a limit reached by the account being looked up.
         */
        public TargetRateLimited() {
            super("The account being looked up received too many username key attempts", ERROR_CODE);
        }
    }
}
