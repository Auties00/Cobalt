package com.github.auties00.cobalt.device.key;

import com.github.auties00.cobalt.meta.annotation.WhatsAppWebExport;
import com.github.auties00.cobalt.meta.annotation.WhatsAppWebModule;
import com.github.auties00.cobalt.meta.model.WhatsAppAdaptation;
import com.github.auties00.cobalt.props.ABPropsService;
import com.github.auties00.cobalt.stanza.model.Stanza;
import com.github.auties00.cobalt.stanza.model.StanzaBuilder;
import com.github.auties00.cobalt.wire.core.util.DataUtils;
import com.github.auties00.cobalt.wire.linked.props.ABProp;
import com.github.auties00.libsignal.key.SignalKyberPreKeyPair;
import com.github.auties00.libsignal.state.SignalPreKeyBundleBuilder;

import java.util.Objects;

/**
 * Holds the post-quantum gates and the Kyber pre-key stanza codec shared by the pre-key upload,
 * pre-key fetch and retry receipt paths.
 *
 * <p>A Kyber pre-key travels as
 * {@snippet :
 *     <pqkey>
 *       <id>3-byte big-endian id</id>
 *       <value>1568-byte ML-KEM-1024 public key</value>
 *       <signature>64-byte XEdDSA signature over the value</signature>
 *     </pqkey>
 * }
 * where the outer tag is {@code key} inside a {@code <pq_list>}, {@code pq_last_resort_key} in an
 * initial upload, and {@code pqkey} (or the deprecated {@code pq}) in a bundle or retry receipt.
 */
@WhatsAppWebModule(moduleName = "WAWebPQGatingUtils")
@WhatsAppWebModule(moduleName = "WAWebSignalUtilsApi")
@WhatsAppWebModule(moduleName = "WAWebRetryRequestParser")
@WhatsAppWebModule(moduleName = "WASignalPQTypes")
public final class DeviceKyberPreKeyUtils {
    /**
     * The length in bytes of an ML-KEM-1024 public key.
     */
    @WhatsAppWebExport(moduleName = "WASignalPQTypes", exports = "KYBER_PUBLIC_KEY_BYTES",
            adaptation = WhatsAppAdaptation.DIRECT)
    public static final int PUBLIC_KEY_LENGTH = 1568;

    /**
     * The length in bytes of the signature over a Kyber public key.
     */
    @WhatsAppWebExport(moduleName = "WASignalPQTypes", exports = "KYBER_SIGNATURE_BYTES",
            adaptation = WhatsAppAdaptation.DIRECT)
    public static final int SIGNATURE_LENGTH = 64;

    /**
     * The length in bytes of an encoded Kyber pre-key id.
     */
    private static final int ID_LENGTH = 3;

    /**
     * Prevents instantiation of this utility class.
     *
     * @throws AssertionError always
     */
    private DeviceKyberPreKeyUtils() {
        throw new AssertionError();
    }

    /**
     * Returns whether this client generates and uploads Kyber pre-keys.
     *
     * @param abPropsService the AB props service to read
     * @return whether {@code pq_keys_upload} is enabled
     */
    @WhatsAppWebExport(moduleName = "WAWebPQGatingUtils", exports = "isPqKeysUploadEnabled",
            adaptation = WhatsAppAdaptation.DIRECT)
    public static boolean isPqKeysUploadEnabled(ABPropsService abPropsService) {
        return abPropsService.getBool(ABProp.PQ_KEYS_UPLOAD);
    }

    /**
     * Returns whether this client creates PQXDH sessions for one-to-one chats.
     *
     * @param abPropsService the AB props service to read
     * @return whether both {@code pq_keys_upload} and {@code pq_1on1_message_enabled} are enabled
     */
    @WhatsAppWebExport(moduleName = "WAWebPQGatingUtils", exports = "isPq1on1MessageEnabled",
            adaptation = WhatsAppAdaptation.DIRECT)
    public static boolean isPq1on1MessageEnabled(ABPropsService abPropsService) {
        return isPqKeysUploadEnabled(abPropsService)
               && abPropsService.getBool(ABProp.PQ_1ON1_MESSAGE_ENABLED);
    }

    /**
     * Encodes a Kyber pre-key under the given tag.
     *
     * @param description the outer tag
     * @param preKey      the Kyber pre-key to encode
     * @return the encoded stanza
     */
    @WhatsAppWebExport(moduleName = "WAWebSignalUtilsApi", exports = "xmppPqPreKey",
            adaptation = WhatsAppAdaptation.ADAPTED)
    public static Stanza encode(String description, SignalKyberPreKeyPair preKey) {
        Objects.requireNonNull(description, "description cannot be null");
        Objects.requireNonNull(preKey, "preKey cannot be null");
        var idNode = new StanzaBuilder()
                .description("id")
                .content(DataUtils.intToBytes(preKey.id(), ID_LENGTH))
                .build();
        var valueNode = new StanzaBuilder()
                .description("value")
                .content(preKey.publicKey())
                .build();
        var signatureNode = new StanzaBuilder()
                .description("signature")
                .content(preKey.signature())
                .build();
        return new StanzaBuilder()
                .description(description)
                .content(idNode, valueNode, signatureNode)
                .build();
    }

    /**
     * Reads the Kyber pre-key carried by a bundle or retry {@code <keys>} stanza into a bundle
     * builder.
     *
     * @implNote
     * This implementation reads {@code <pqkey>} and falls back to the deprecated {@code <pq>}, and
     * treats a malformed key as absent, as {@code WAWebRetryRequestParser} does.
     *
     * @param parent  the stanza that holds the Kyber pre-key
     * @param builder the bundle builder to fill
     * @return whether a well-formed Kyber pre-key was read
     */
    @WhatsAppWebExport(moduleName = "WAWebRetryRequestParser", exports = "default",
            adaptation = WhatsAppAdaptation.ADAPTED)
    public static boolean parse(Stanza parent, SignalPreKeyBundleBuilder builder) {
        Objects.requireNonNull(parent, "parent cannot be null");
        Objects.requireNonNull(builder, "builder cannot be null");
        var node = parent.getChild("pqkey")
                .or(() -> parent.getChild("pq"));
        if (node.isEmpty()) {
            return false;
        }
        var id = node.get().getChild("id")
                .flatMap(Stanza::toContentBytes)
                .filter(bytes -> bytes.length == ID_LENGTH)
                .orElse(null);
        var value = node.get().getChild("value")
                .flatMap(Stanza::toContentBytes)
                .filter(bytes -> bytes.length == PUBLIC_KEY_LENGTH)
                .orElse(null);
        var signature = node.get().getChild("signature")
                .flatMap(Stanza::toContentBytes)
                .filter(bytes -> bytes.length == SIGNATURE_LENGTH)
                .orElse(null);
        if (id == null || value == null || signature == null) {
            return false;
        }
        builder.kyberPreKeyId(((id[0] & 0xFF) << 16) | ((id[1] & 0xFF) << 8) | (id[2] & 0xFF))
                .kyberPreKeyPublic(value)
                .kyberPreKeySignature(signature);
        return true;
    }
}
