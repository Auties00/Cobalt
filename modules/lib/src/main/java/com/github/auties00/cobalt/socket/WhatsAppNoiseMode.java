package com.github.auties00.cobalt.socket;

/**
 * Selects the Noise handshake pattern family negotiated by {@link WhatsAppSocketClient}.
 */
public enum WhatsAppNoiseMode {
    /**
     * Classical Noise ({@code Noise_XX_25519_AESGCM_SHA256}, or {@code Noise_IK_25519_AESGCM_SHA256}
     * with automatic {@code Noise_XXfallback_25519_AESGCM_SHA256} recovery when cached server keys
     * are provided).
     */
    CLASSICAL,
    /**
     * Post-quantum Noise using X25519 + FIPS 203 ML-KEM-512 ({@code Noise_XXkem-FS},
     * {@code Noise_IKkem-FS}, and automatic {@code Noise_XXkem-FSfallback} recovery).
     */
    PQ
}
