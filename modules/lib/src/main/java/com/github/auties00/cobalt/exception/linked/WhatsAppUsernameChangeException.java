package com.github.auties00.cobalt.exception.linked;

import com.github.auties00.cobalt.client.linked.WhatsAppLinkedClientErrorResult;

import java.util.Optional;

/**
 * Sealed root for the reasons the server gives when it refuses to change the username of this account.
 *
 * <p>The nested subtypes tell the user what to do next: pick another username ({@link NotAvailable}), try again later
 * ({@link ChangeLimitReached}) or keep the present username ({@link ChangeBlocked}). All of them are local to one
 * request and leave the session running.
 *
 * @see NotAvailable
 * @see ChangeLimitReached
 * @see ChangeBlocked
 */
public abstract sealed class WhatsAppUsernameChangeException
        extends WhatsAppLinkedException
        permits WhatsAppUsernameChangeException.NotAvailable,
                WhatsAppUsernameChangeException.ChangeLimitReached,
                WhatsAppUsernameChangeException.ChangeBlocked {

    /**
     * The error code reported by the server.
     */
    private final int errorCode;

    /**
     * Constructs a new username change exception.
     *
     * @param message   the detail message
     * @param errorCode the error code reported by the server
     */
    protected WhatsAppUsernameChangeException(String message, int errorCode) {
        super(message);
        this.errorCode = errorCode;
    }

    /**
     * Returns the exception that matches an error code.
     *
     * @param errorCode the error code reported by the server
     * @return the exception, or {@link Optional#empty()} when the code is not specific to username changes
     */
    public static Optional<WhatsAppUsernameChangeException> of(int errorCode) {
        return switch (errorCode) {
            case NotAvailable.ERROR_CODE -> Optional.of(new NotAvailable());
            case ChangeLimitReached.ERROR_CODE -> Optional.of(new ChangeLimitReached());
            case ChangeBlocked.ERROR_CODE -> Optional.of(new ChangeBlocked());
            default -> Optional.empty();
        };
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
     * This implementation always returns {@link WhatsAppLinkedClientErrorResult#DISCARD}: a refused username change
     * never invalidates the session.
     */
    @Override
    public final WhatsAppLinkedClientErrorResult toErrorResult() {
        return WhatsAppLinkedClientErrorResult.DISCARD;
    }

    /**
     * Thrown when the requested username cannot be claimed, for example because another account uses it.
     */
    public static final class NotAvailable extends WhatsAppUsernameChangeException {
        /**
         * The error code the server uses for this failure.
         */
        public static final int ERROR_CODE = 40601;

        /**
         * Constructs a new exception for a username that cannot be claimed.
         */
        public NotAvailable() {
            super("The username is not available", ERROR_CODE);
        }
    }

    /**
     * Thrown when this account changed its username too many times.
     */
    public static final class ChangeLimitReached extends WhatsAppUsernameChangeException {
        /**
         * The error code the server uses for this failure.
         */
        public static final int ERROR_CODE = 40602;

        /**
         * Constructs a new exception for an account that changed its username too many times.
         */
        public ChangeLimitReached() {
            super("The username was changed too many times", ERROR_CODE);
        }
    }

    /**
     * Thrown when the server does not let this account change its username.
     */
    public static final class ChangeBlocked extends WhatsAppUsernameChangeException {
        /**
         * The error code the server uses for this failure.
         */
        public static final int ERROR_CODE = 40603;

        /**
         * Constructs a new exception for an account that may not change its username.
         */
        public ChangeBlocked() {
            super("This account is not allowed to change its username", ERROR_CODE);
        }
    }
}
