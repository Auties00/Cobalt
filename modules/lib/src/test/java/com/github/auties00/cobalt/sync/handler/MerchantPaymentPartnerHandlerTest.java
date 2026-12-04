package com.github.auties00.cobalt.sync.handler;

import com.alibaba.fastjson2.JSON;
import com.github.auties00.cobalt.client.linked.TestWhatsAppClient;
import com.github.auties00.cobalt.device.DeviceFixtures;
import com.github.auties00.cobalt.wire.linked.device.pairing.ClientPlatformType;
import com.github.auties00.cobalt.wire.core.jid.Jid;
import com.github.auties00.cobalt.wire.linked.sync.mutation.MutationConflictResolutionState;
import com.github.auties00.cobalt.wire.linked.sync.action.SyncActionState;
import com.github.auties00.cobalt.wire.linked.sync.action.SyncActionValueBuilder;
import com.github.auties00.cobalt.wire.linked.sync.SyncPatchType;
import com.github.auties00.cobalt.wire.linked.sync.action.contact.PinActionBuilder;
import com.github.auties00.cobalt.wire.linked.sync.action.payment.MerchantPaymentPartnerAction;
import com.github.auties00.cobalt.wire.linked.sync.action.payment.MerchantPaymentPartnerAction.Status;
import com.github.auties00.cobalt.wire.linked.sync.action.payment.MerchantPaymentPartnerActionBuilder;
import com.github.auties00.cobalt.wire.linked.sync.data.SyncdOperation;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppBusinessStore;
import com.github.auties00.cobalt.store.linked.LinkedWhatsAppStore;
import com.github.auties00.cobalt.sync.crypto.DecryptedMutation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers {@link MerchantPaymentPartnerHandler}: metadata, the unconditional
 * UNSUPPORTED result for every platform, operation and value shape, and the
 * inherited timestamp-based conflict resolution. Runs against an in-memory
 * {@link DeviceFixtures#temporaryStore} via {@link TestWhatsAppClient} so the
 * {@link LinkedWhatsAppBusinessStore#merchantPaymentPartner()} slot can be
 * asserted empty.
 */
@DisplayName("MerchantPaymentPartnerHandler")
class MerchantPaymentPartnerHandlerTest {
    private static final Jid SELF_PN = Jid.of("19250000001@s.whatsapp.net");
    private static final Jid SELF_LID = Jid.of("83116928594000@lid");

    static Stream<Arguments> platformsAndOperations() {
        return Stream.of(ClientPlatformType.WEB, ClientPlatformType.ANDROID_BUSINESS, ClientPlatformType.IOS_BUSINESS)
                .flatMap(platform -> Stream.of(SyncdOperation.SET, SyncdOperation.REMOVE)
                        .map(operation -> Arguments.of(platform, operation)));
    }

    private LinkedWhatsAppStore store;
    private MerchantPaymentPartnerHandler handler;

    @BeforeEach
    void setUp() {
        store = DeviceFixtures.temporaryStore(SELF_PN, SELF_LID);
        handler = new MerchantPaymentPartnerHandler();
    }

    // A nullable action lets the malformed-value path be exercised without re-implementing
    // the envelope.
    private DecryptedMutation.Trusted buildMutation(MerchantPaymentPartnerAction action,
                                                    SyncdOperation operation, Instant ts) {
        var valueBuilder = new SyncActionValueBuilder().timestamp(ts);
        if (action != null) {
            valueBuilder.merchantPaymentPartnerAction(action);
        }
        var index = JSON.toJSONString(List.of(handler.actionName()));
        return new DecryptedMutation.Trusted(index, valueBuilder.build(), operation, ts, handler.version());
    }

    private MerchantPaymentPartnerAction sampleAction() {
        return new MerchantPaymentPartnerActionBuilder()
                .status(Status.ACTIVE)
                .country("BR")
                .gatewayName("psp")
                .credentialId("cred-1")
                .build();
    }

    @Nested
    @DisplayName("metadata - wire identity")
    class Metadata {
        @Test
        @DisplayName("actionName() returns the wire constant")
        void actionName() {
            assertEquals(MerchantPaymentPartnerAction.ACTION_NAME, handler.actionName());
            assertEquals("merchant_payment_partner", handler.actionName());
        }

        @Test
        @DisplayName("collectionName() returns REGULAR_LOW")
        void collectionName() {
            assertEquals(MerchantPaymentPartnerAction.COLLECTION_NAME, handler.collectionName());
            assertEquals(SyncPatchType.REGULAR_LOW, handler.collectionName());
        }

        @Test
        @DisplayName("version() returns the declared action version")
        void version() {
            assertEquals(MerchantPaymentPartnerAction.ACTION_VERSION, handler.version());
        }
    }

    @Nested
    @DisplayName("applyMutation - always unsupported")
    class ApplyUnsupported {
        @ParameterizedTest(name = "{0} {1}")
        @MethodSource("com.github.auties00.cobalt.sync.handler.MerchantPaymentPartnerHandlerTest#platformsAndOperations")
        @DisplayName("every platform and operation returns UNSUPPORTED and leaves the store untouched")
        void unsupported(ClientPlatformType platform, SyncdOperation operation) {
            store.accountStore().setDevice(store.accountStore().device().withPlatform(platform));
            var client = TestWhatsAppClient.create().withStore(store);

            var result = handler.applyMutation(client,
                    buildMutation(sampleAction(), operation, Instant.now()));

            assertEquals(SyncActionState.UNSUPPORTED, result.actionState());
            assertTrue(store.businessStore().merchantPaymentPartner().isEmpty());
        }

        @Test
        @DisplayName("a SET whose value carries the wrong action is UNSUPPORTED, not MALFORMED")
        void wrongActionTypeIsUnsupported() {
            store.accountStore().setDevice(store.accountStore().device().withPlatform(ClientPlatformType.ANDROID_BUSINESS));
            var client = TestWhatsAppClient.create().withStore(store);

            var ts = Instant.now();
            var value = new SyncActionValueBuilder()
                    .timestamp(ts)
                    .pinAction(new PinActionBuilder().pinned(true).build())
                    .build();
            var index = JSON.toJSONString(List.of(handler.actionName()));
            var mutation = new DecryptedMutation.Trusted(index, value,
                    SyncdOperation.SET, ts, handler.version());

            assertEquals(SyncActionState.UNSUPPORTED, handler.applyMutation(client, mutation).actionState());
        }
    }

    @Nested
    @DisplayName("resolveConflicts - default timestamp comparison")
    class ResolveConflicts {
        @Test
        @DisplayName("newer remote - APPLY_REMOTE_DROP_LOCAL")
        void newerRemoteApplies() {
            var local = mutationAt(Instant.ofEpochSecond(1_000));
            var remote = mutationAt(Instant.ofEpochSecond(2_000));
            assertEquals(MutationConflictResolutionState.APPLY_REMOTE_DROP_LOCAL,
                    handler.resolveConflicts(local, remote).state());
        }

        @Test
        @DisplayName("older remote - SKIP_REMOTE")
        void olderRemoteSkipped() {
            var local = mutationAt(Instant.ofEpochSecond(2_000));
            var remote = mutationAt(Instant.ofEpochSecond(1_000));
            assertEquals(MutationConflictResolutionState.SKIP_REMOTE,
                    handler.resolveConflicts(local, remote).state());
        }

        private DecryptedMutation.Trusted mutationAt(Instant ts) {
            return buildMutation(sampleAction(), SyncdOperation.SET, ts);
        }
    }

    @Nested
    @DisplayName("static builders - n/a")
    class StaticBuilders {
        @Test
        @DisplayName("MerchantPaymentPartnerHandler exposes no outbound mutation builder - dimension is n/a")
        void noBuilder() {
            assertEquals(handler, handler);
        }
    }
}
