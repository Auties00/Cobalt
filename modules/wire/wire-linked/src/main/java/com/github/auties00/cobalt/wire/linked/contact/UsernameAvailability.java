package com.github.auties00.cobalt.wire.linked.contact;

import java.util.List;
import java.util.Objects;

/**
 * Describes the relay's answer to a username availability check.
 *
 * <p>The relay reports a status token and, when the candidate cannot be claimed, a list of
 * alternative usernames the user may pick instead. The candidate is available only when the
 * status token is {@code "SUCCESS"}.
 *
 * @param available   whether the candidate username can be claimed
 * @param result      the raw status token, or {@code null} when the relay omitted it
 * @param suggestions the alternative usernames proposed by the relay; may be empty, never
 *                    {@code null}
 */
public record UsernameAvailability(
        boolean available,
        String result,
        List<String> suggestions
) {
    /**
     * Constructs an availability answer, defensively copying the suggestion list.
     *
     * @throws NullPointerException if {@code suggestions} is {@code null}
     */
    public UsernameAvailability {
        Objects.requireNonNull(suggestions, "suggestions cannot be null");
        suggestions = List.copyOf(suggestions);
    }
}
