package com.github.auties00.cobalt.client.linked;

/**
 * Describes a device agent synced by a WhatsApp Business account.
 *
 * @param id the agent identifier
 * @param name the display name, using the business name for the primary device when available
 * @param deviceId the device identifier, or -1 when unknown
 * @param deleted whether the agent is marked deleted
 * @param currentDevice whether this agent represents this client
 */
public record BusinessAgent(String id, String name, int deviceId, boolean deleted, boolean currentDevice) {
}
