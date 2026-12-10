package com.github.auties00.cobalt.socket;

import com.github.auties00.cobalt.socket.datagram.WhatsAppDatagramInputStream;
import com.github.auties00.cobalt.socket.datagram.WhatsAppDatagramOutputStream;
import com.github.auties00.cobalt.wire.linked.device.pairing.HandshakeMessage;
import com.github.auties00.cobalt.wire.linked.device.pairing.HandshakeMessageBuilder;
import com.github.auties00.cobalt.wire.linked.device.pairing.HandshakeMessageClientFinishBuilder;
import com.github.auties00.cobalt.wire.linked.device.pairing.HandshakeMessageClientHelloBuilder;
import com.github.auties00.cobalt.wire.linked.device.pairing.HandshakeMessageServerHelloBuilder;
import com.github.auties00.curve25519.Curve25519;
import com.github.auties00.libsignal.key.SignalIdentityKeyPair;
import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class WhatsAppSocketHandshakePqTest {
    private static final byte[] PROLOGUE = {'W', 'A', 6, 3};

    @Test
    void mlkem512KeypairSpkiAndEncapsulateRoundTrip() throws Exception {
        var kp = WhatsAppSocketHandshake.generateMlkem512KeyPair();
        var rawPub = WhatsAppSocketHandshake.extractRawMlkem512PublicKey(kp.getPublic());
        assertEquals(WhatsAppSocketHandshake.MLKEM512_PUBLIC_KEY_LEN, rawPub.length);

        var encap = WhatsAppSocketHandshake.encapsulateMlkem512(rawPub);
        assertEquals(WhatsAppSocketHandshake.MLKEM512_CIPHERTEXT_LEN, encap.ciphertext().length);
        assertEquals(WhatsAppSocketHandshake.MLKEM512_SHARED_SECRET_LEN, encap.sharedSecret().length);

        var decapsulated = WhatsAppSocketHandshake.decapsulateMlkem512(kp.getPrivate(), encap.ciphertext());
        assertArrayEquals(encap.sharedSecret(), decapsulated);
    }

    @Test
    void protocolNameInitialHashMatchesNoiseSpec() throws Exception {
        var xxHash = WhatsAppSocketHandshake.protocolNameInitialHash(WhatsAppSocketHandshake.NOISE_XX);
        assertEquals(32, xxHash.length);
        assertArrayEquals("Noise_XX_25519_AESGCM_SHA256\0\0\0\0".getBytes(StandardCharsets.UTF_8), xxHash);

        var pqHash = WhatsAppSocketHandshake.protocolNameInitialHash(WhatsAppSocketHandshake.NOISE_XXKEM_FS);
        var expectedPq = MessageDigest.getInstance("SHA-256")
                .digest(WhatsAppSocketHandshake.NOISE_XXKEM_FS.getBytes(StandardCharsets.UTF_8));
        assertArrayEquals(expectedPq, pqHash);
    }

    @Test
    void pqTlvCodecsRoundTripAndRejectMalformedInputs() throws Exception {
        var kp = WhatsAppSocketHandshake.generateMlkem512KeyPair();
        var rawPub = WhatsAppSocketHandshake.extractRawMlkem512PublicKey(kp.getPublic());
        var cert = new byte[]{0x0a, 0x04, 0x11, 0x22, 0x33, 0x44};

        var payload = WhatsAppSocketHandshake.encodePqServerHelloPayload(rawPub, cert);
        assertEquals(WhatsAppSocketHandshake.PQ_SERVER_HELLO_TLV_PREFIX_LEN + cert.length, payload.length);
        var parsed = WhatsAppSocketHandshake.parsePqServerHelloPayload(payload);
        assertArrayEquals(rawPub, parsed.mlkem512PublicKey());
        assertArrayEquals(cert, parsed.certChain());

        assertThrows(IOException.class, () -> WhatsAppSocketHandshake.parsePqServerHelloPayload(
                new byte[WhatsAppSocketHandshake.PQ_SERVER_HELLO_TLV_PREFIX_LEN]));
        var badTag = payload.clone();
        badTag[0] = 0x0a;
        assertThrows(IOException.class, () -> WhatsAppSocketHandshake.parsePqServerHelloPayload(badTag));

        var ct = new byte[WhatsAppSocketHandshake.MLKEM512_CIPHERTEXT_LEN];
        Arrays.fill(ct, (byte) 0x5a);
        var clientTlv = WhatsAppSocketHandshake.encodePqIkClientCiphertextTlv(ct);
        assertEquals(771, clientTlv.length);
        assertEquals(0x01, clientTlv[0]);

        var serverTlv = clientTlv.clone();
        serverTlv[0] = 0x04;
        assertArrayEquals(ct, WhatsAppSocketHandshake.decodePqIkServerCiphertextTlv(serverTlv));
        assertThrows(IOException.class, () -> WhatsAppSocketHandshake.decodePqIkServerCiphertextTlv(clientTlv));
    }

    private static WhatsAppSocketHandshake newMemoryHandshake(String pattern, byte[] inbound) throws Exception {
        return new WhatsAppSocketHandshake(
                new WhatsAppDatagramInputStream(new ByteArrayInputStream(inbound)),
                new WhatsAppDatagramOutputStream(new ByteArrayOutputStream()),
                PROLOGUE,
                pattern
        );
    }

    private static void assertTransportKeysMatch(byte[] clientKeys, byte[] serverKeys) throws GeneralSecurityException {
        // clientKeys = clientWrite(32) || clientRead(32)
        // serverKeys = clientWrite(32) || clientRead(32) (symmetric HKDF output)
        assertArrayEquals(clientKeys, serverKeys);

        var writeKey = new SecretKeySpec(clientKeys, 0, 32, "AES");
        var readKey = new SecretKeySpec(clientKeys, 32, 32, "AES");
        var nonce = new byte[12];

        var enc = Cipher.getInstance("AES/GCM/NoPadding");
        enc.init(Cipher.ENCRYPT_MODE, writeKey, new GCMParameterSpec(128, nonce));
        var ct = enc.doFinal("cobalt-pq-transport".getBytes(StandardCharsets.UTF_8));

        var dec = Cipher.getInstance("AES/GCM/NoPadding");
        dec.init(Cipher.DECRYPT_MODE, writeKey, new GCMParameterSpec(128, nonce));
        assertArrayEquals("cobalt-pq-transport".getBytes(StandardCharsets.UTF_8), dec.doFinal(ct));
        assertEquals(32, readKey.getEncoded().length);
    }

    @Test
    void xxKemFsRoundTripDerivesMatchingTransportKeys() throws Exception {
        var clientEph = SignalIdentityKeyPair.random();
        var clientStatic = SignalIdentityKeyPair.random();
        var serverEph = SignalIdentityKeyPair.random();
        var serverStatic = SignalIdentityKeyPair.random();
        var serverKem = WhatsAppSocketHandshake.generateMlkem512KeyPair();
        var serverKemPub = WhatsAppSocketHandshake.extractRawMlkem512PublicKey(serverKem.getPublic());
        var fakeCert = "fake-cert-chain".getBytes(StandardCharsets.UTF_8);
        var clientPayload = "cobalt-xxkem-fs-payload".getBytes(StandardCharsets.UTF_8);

        try (var client = newMemoryHandshake(WhatsAppSocketHandshake.NOISE_XXKEM_FS, new byte[0]);
             var server = newMemoryHandshake(WhatsAppSocketHandshake.NOISE_XXKEM_FS, new byte[0])) {

            // Message 1: ClientHello
            client.updateHash(clientEph.publicKey().toEncodedPoint());
            server.updateHash(clientEph.publicKey().toEncodedPoint());

            // Message 2: ServerHello
            server.updateHash(serverEph.publicKey().toEncodedPoint());
            server.mixIntoKey(Curve25519.sharedKey(
                    serverEph.privateKey().toEncodedPoint(), clientEph.publicKey().toEncodedPoint()));
            var encServerStatic = server.cipher(serverStatic.publicKey().toEncodedPoint(), true);
            server.mixIntoKey(Curve25519.sharedKey(
                    serverStatic.privateKey().toEncodedPoint(), clientEph.publicKey().toEncodedPoint()));
            var encServerPayload = server.cipher(
                    WhatsAppSocketHandshake.encodePqServerHelloPayload(serverKemPub, fakeCert), true);

            // Client processes ServerHello + builds ClientFinish
            client.updateHash(serverEph.publicKey().toEncodedPoint());
            client.mixIntoKey(Curve25519.sharedKey(
                    clientEph.privateKey().toEncodedPoint(), serverEph.publicKey().toEncodedPoint()));
            var decServerStatic = client.cipher(encServerStatic, false);
            assertArrayEquals(serverStatic.publicKey().toEncodedPoint(), decServerStatic);
            client.mixIntoKey(Curve25519.sharedKey(
                    clientEph.privateKey().toEncodedPoint(), decServerStatic));
            var decServerPayload = client.cipher(encServerPayload, false);
            var parsed = WhatsAppSocketHandshake.parsePqServerHelloPayload(decServerPayload);
            assertArrayEquals(serverKemPub, parsed.mlkem512PublicKey());
            assertArrayEquals(fakeCert, parsed.certChain());

            // KEM step BEFORE ClientFinish.static
            var encap = WhatsAppSocketHandshake.encapsulateMlkem512(parsed.mlkem512PublicKey());
            client.updateHash(encap.ciphertext());
            client.mixIntoKey(encap.sharedSecret());

            var encClientStatic = client.cipher(clientStatic.publicKey().toEncodedPoint(), true);
            client.mixIntoKey(Curve25519.sharedKey(
                    clientStatic.privateKey().toEncodedPoint(), serverEph.publicKey().toEncodedPoint()));
            var encClientPayload = client.cipher(clientPayload, true);

            // Server processes ClientFinish
            var serverSs = WhatsAppSocketHandshake.decapsulateMlkem512(serverKem.getPrivate(), encap.ciphertext());
            server.updateHash(encap.ciphertext());
            server.mixIntoKey(serverSs);
            var decClientStatic = server.cipher(encClientStatic, false);
            assertArrayEquals(clientStatic.publicKey().toEncodedPoint(), decClientStatic);
            server.mixIntoKey(Curve25519.sharedKey(
                    serverEph.privateKey().toEncodedPoint(), decClientStatic));
            assertArrayEquals(clientPayload, server.cipher(encClientPayload, false));

            assertTransportKeysMatch(client.finish(), server.finish());
        }
    }

    @Test
    void ikKemFsAndFallbackRoundTripsDeriveMatchingTransportKeys() throws Exception {
        var clientEph = SignalIdentityKeyPair.random();
        var clientStatic = SignalIdentityKeyPair.random();
        var serverEph = SignalIdentityKeyPair.random();
        var serverStatic = SignalIdentityKeyPair.random();
        var serverKem = WhatsAppSocketHandshake.generateMlkem512KeyPair();
        var serverKemPub = WhatsAppSocketHandshake.extractRawMlkem512PublicKey(serverKem.getPublic());
        var clientPayload = "cobalt-ikkem-fs-payload".getBytes(StandardCharsets.UTF_8);

        // 1. Accepted IKkem-FS
        try (var client = newMemoryHandshake(WhatsAppSocketHandshake.NOISE_IKKEM_FS, new byte[0]);
             var server = newMemoryHandshake(WhatsAppSocketHandshake.NOISE_IKKEM_FS, new byte[0])) {

            // Pre-message <- s (X25519 ONLY)
            client.updateHash(serverStatic.publicKey().toEncodedPoint());
            server.updateHash(serverStatic.publicKey().toEncodedPoint());

            // -> e
            client.updateHash(clientEph.publicKey().toEncodedPoint());
            server.updateHash(clientEph.publicKey().toEncodedPoint());

            // -> ekem
            var encap1 = WhatsAppSocketHandshake.encapsulateMlkem512(serverKemPub);
            var extCtTlv = WhatsAppSocketHandshake.encodePqIkClientCiphertextTlv(encap1.ciphertext());
            client.updateHash(encap1.ciphertext());
            client.mixIntoKey(encap1.sharedSecret());

            // -> ekem_eph
            var clientKemEph = WhatsAppSocketHandshake.generateMlkem512KeyPair();
            var clientKemEphPub = WhatsAppSocketHandshake.extractRawMlkem512PublicKey(clientKemEph.getPublic());
            var ephPayload = new byte[WhatsAppSocketHandshake.IK_EPHEMERAL_PAYLOAD_LEN];
            System.arraycopy(WhatsAppSocketHandshake.CLIENT_KEM_EPHEMERAL_PREFIX, 0, ephPayload, 0, 2);
            System.arraycopy(clientKemEphPub, 0, ephPayload, 2, WhatsAppSocketHandshake.MLKEM512_PUBLIC_KEY_LEN);
            var extEphTlv = WhatsAppSocketHandshake.encodePqIkClientEphemeralTlv(ephPayload);
            client.updateHash(ephPayload);

            // -> es, combined s || payload, ss
            client.mixIntoKey(Curve25519.sharedKey(
                    clientEph.privateKey().toEncodedPoint(), serverStatic.publicKey().toEncodedPoint()));
            var combined = new byte[32 + clientPayload.length];
            System.arraycopy(clientStatic.publicKey().toEncodedPoint(), 0, combined, 0, 32);
            System.arraycopy(clientPayload, 0, combined, 32, clientPayload.length);
            var encCombined = client.cipher(combined, true);
            client.mixIntoKey(Curve25519.sharedKey(
                    clientStatic.privateKey().toEncodedPoint(), serverStatic.publicKey().toEncodedPoint()));

            // Verify protobuf round-trip fields
            var ch = new HandshakeMessageBuilder()
                    .clientHello(new HandshakeMessageClientHelloBuilder()
                            .ephemeral(clientEph.publicKey().toEncodedPoint())
                            .payload(encCombined)
                            .extendedCiphertext(extCtTlv)
                            .extendedEphemeral(extEphTlv)
                            .pqMode(HandshakeMessage.HandshakePqMode.IKKEM_FS)
                            .build())
                    .build();
            assertEquals(HandshakeMessage.HandshakePqMode.IKKEM_FS, ch.clientHello().orElseThrow().pqMode().orElseThrow());
            assertTrue(ch.clientHello().orElseThrow()._static().isEmpty());

            // Server processes IKkem-FS ClientHello
            var ct1 = Arrays.copyOfRange(extCtTlv, 3, extCtTlv.length);
            var ss1 = WhatsAppSocketHandshake.decapsulateMlkem512(serverKem.getPrivate(), ct1);
            server.updateHash(ct1);
            server.mixIntoKey(ss1);
            var srvEphPayload = Arrays.copyOfRange(extEphTlv, 3, extEphTlv.length);
            server.updateHash(srvEphPayload);
            server.mixIntoKey(Curve25519.sharedKey(
                    serverStatic.privateKey().toEncodedPoint(), clientEph.publicKey().toEncodedPoint()));
            var decCombined = server.cipher(encCombined, false);
            var decCs = Arrays.copyOfRange(decCombined, 0, 32);
            var decPayload = Arrays.copyOfRange(decCombined, 32, decCombined.length);
            assertArrayEquals(clientStatic.publicKey().toEncodedPoint(), decCs);
            assertArrayEquals(clientPayload, decPayload);
            server.mixIntoKey(Curve25519.sharedKey(serverStatic.privateKey().toEncodedPoint(), decCs));

            // Server sends IKkem-FS ServerHello
            server.updateHash(serverEph.publicKey().toEncodedPoint());
            var encap2 = WhatsAppSocketHandshake.encapsulateMlkem512(Arrays.copyOfRange(srvEphPayload, 2, srvEphPayload.length));
            server.updateHash(encap2.ciphertext());
            server.mixIntoKey(encap2.sharedSecret());
            server.mixIntoKey(Curve25519.sharedKey(
                    serverEph.privateKey().toEncodedPoint(), clientEph.publicKey().toEncodedPoint()));
            server.mixIntoKey(Curve25519.sharedKey(serverEph.privateKey().toEncodedPoint(), decCs));
            var encSp = server.cipher(new byte[0], true);

            var ct2Tlv = new byte[WhatsAppSocketHandshake.IK_CIPHERTEXT_TLV_LEN];
            ct2Tlv[0] = WhatsAppSocketHandshake.TLV_TAG_SERVER_IK_CIPHERTEXT;
            ct2Tlv[1] = 0x03;
            ct2Tlv[2] = 0x00;
            System.arraycopy(encap2.ciphertext(), 0, ct2Tlv, 3, WhatsAppSocketHandshake.MLKEM512_CIPHERTEXT_LEN);
            var sh = new HandshakeMessageBuilder()
                    .serverHello(new HandshakeMessageServerHelloBuilder()
                            .ephemeral(serverEph.publicKey().toEncodedPoint())
                            .payload(encSp)
                            .extendedCiphertext(ct2Tlv)
                            .build())
                    .build();

            // Client processes IKkem-FS ServerHello
            client.updateHash(sh.serverHello().orElseThrow().ephemeral().orElseThrow());
            var ct2 = WhatsAppSocketHandshake.decodePqIkServerCiphertextTlv(
                    sh.serverHello().orElseThrow().extendedCiphertext().orElseThrow());
            var ss2 = WhatsAppSocketHandshake.decapsulateMlkem512(clientKemEph.getPrivate(), ct2);
            client.updateHash(ct2);
            client.mixIntoKey(ss2);
            client.mixIntoKey(Curve25519.sharedKey(
                    clientEph.privateKey().toEncodedPoint(), serverEph.publicKey().toEncodedPoint()));
            client.mixIntoKey(Curve25519.sharedKey(
                    clientStatic.privateKey().toEncodedPoint(), serverEph.publicKey().toEncodedPoint()));
            assertArrayEquals(new byte[0], client.cipher(encSp, false));

            assertTransportKeysMatch(client.finish(), server.finish());
        }

        // 2. Fallback via resetPattern (XXkem-FSfallback & classical XXfallback)
        for (var fallbackPattern : new String[]{
                WhatsAppSocketHandshake.NOISE_XXKEM_FS_FALLBACK,
                WhatsAppSocketHandshake.NOISE_XXFALLBACK
        }) {
            var isPq = fallbackPattern.equals(WhatsAppSocketHandshake.NOISE_XXKEM_FS_FALLBACK);
            try (var client = newMemoryHandshake(isPq ? WhatsAppSocketHandshake.NOISE_IKKEM_FS : WhatsAppSocketHandshake.NOISE_IK, new byte[0]);
                 var server = newMemoryHandshake(fallbackPattern, new byte[0])) {
                client.resetPattern(fallbackPattern);
                client.updateHash(clientEph.publicKey().toEncodedPoint());
                server.updateHash(clientEph.publicKey().toEncodedPoint());

                server.updateHash(serverEph.publicKey().toEncodedPoint());
                server.mixIntoKey(Curve25519.sharedKey(
                        serverEph.privateKey().toEncodedPoint(), clientEph.publicKey().toEncodedPoint()));
                var encS = server.cipher(serverStatic.publicKey().toEncodedPoint(), true);
                server.mixIntoKey(Curve25519.sharedKey(
                        serverStatic.privateKey().toEncodedPoint(), clientEph.publicKey().toEncodedPoint()));
                var pt = isPq
                        ? WhatsAppSocketHandshake.encodePqServerHelloPayload(serverKemPub, "cert".getBytes(StandardCharsets.UTF_8))
                        : "cert".getBytes(StandardCharsets.UTF_8);
                var encP = server.cipher(pt, true);

                client.updateHash(serverEph.publicKey().toEncodedPoint());
                client.mixIntoKey(Curve25519.sharedKey(
                        clientEph.privateKey().toEncodedPoint(), serverEph.publicKey().toEncodedPoint()));
                var decS = client.cipher(encS, false);
                client.mixIntoKey(Curve25519.sharedKey(clientEph.privateKey().toEncodedPoint(), decS));
                var decP = client.cipher(encP, false);
                if (isPq) {
                    var parsed = WhatsAppSocketHandshake.parsePqServerHelloPayload(decP);
                    var encap = WhatsAppSocketHandshake.encapsulateMlkem512(parsed.mlkem512PublicKey());
                    client.updateHash(encap.ciphertext());
                    client.mixIntoKey(encap.sharedSecret());
                    var ss = WhatsAppSocketHandshake.decapsulateMlkem512(serverKem.getPrivate(), encap.ciphertext());
                    server.updateHash(encap.ciphertext());
                    server.mixIntoKey(ss);
                }

                var encCs = client.cipher(clientStatic.publicKey().toEncodedPoint(), true);
                client.mixIntoKey(Curve25519.sharedKey(
                        clientStatic.privateKey().toEncodedPoint(), serverEph.publicKey().toEncodedPoint()));
                var encCp = client.cipher(clientPayload, true);
                var cf = new HandshakeMessageBuilder()
                        .clientFinish(new HandshakeMessageClientFinishBuilder()
                                ._static(encCs)
                                .payload(encCp)
                                .build())
                        .build();
                assertTrue(cf.clientFinish().isPresent());

                var decCs = server.cipher(encCs, false);
                server.mixIntoKey(Curve25519.sharedKey(serverEph.privateKey().toEncodedPoint(), decCs));
                assertArrayEquals(clientPayload, server.cipher(encCp, false));

                assertTransportKeysMatch(client.finish(), server.finish());
            }
        }
    }
}
