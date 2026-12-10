package com.github.auties00.cobalt.socket;

import java.util.Arrays;
import java.util.Objects;

/**
 * Verified server static public keys cached after a Noise handshake so subsequent
 * connections can attempt 0-RTT {@code IK} or {@code IKkem-FS} resumption.
 */
public final class WhatsAppServerNoiseKeys {
    private final byte[] staticKey;
    private final byte[] mlkem512PublicKey;

    public WhatsAppServerNoiseKeys(byte[] staticKey, byte[] mlkem512PublicKey) {
        Objects.requireNonNull(staticKey, "staticKey");
        if (staticKey.length != 32) {
            throw new IllegalArgumentException("Expected 32-byte X25519 static key, got " + staticKey.length);
        }
        if (mlkem512PublicKey != null && mlkem512PublicKey.length != WhatsAppSocketHandshake.MLKEM512_PUBLIC_KEY_LEN) {
            throw new IllegalArgumentException(
                    "Expected " + WhatsAppSocketHandshake.MLKEM512_PUBLIC_KEY_LEN + "-byte ML-KEM-512 public key, got " + mlkem512PublicKey.length
            );
        }
        this.staticKey = staticKey.clone();
        this.mlkem512PublicKey = mlkem512PublicKey == null ? null : mlkem512PublicKey.clone();
    }

    public byte[] staticKey() {
        return staticKey.clone();
    }

    public byte[] mlkem512PublicKey() {
        return mlkem512PublicKey == null ? null : mlkem512PublicKey.clone();
    }

    public boolean hasMlkem512PublicKey() {
        return mlkem512PublicKey != null && mlkem512PublicKey.length == WhatsAppSocketHandshake.MLKEM512_PUBLIC_KEY_LEN;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof WhatsAppServerNoiseKeys that)) return false;
        return Arrays.equals(staticKey, that.staticKey)
                && Arrays.equals(mlkem512PublicKey, that.mlkem512PublicKey);
    }

    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(staticKey) + Arrays.hashCode(mlkem512PublicKey);
    }
}
