package com.github.auties00.cobalt.sync.handler;

import com.github.auties00.cobalt.client.linked.LinkedWhatsAppClient;
import com.github.auties00.cobalt.meta.annotation.WhatsAppWebExport;
import com.github.auties00.cobalt.meta.annotation.WhatsAppWebModule;
import com.github.auties00.cobalt.meta.model.WhatsAppAdaptation;
import com.github.auties00.cobalt.wire.linked.device.pairing.ClientPlatformType;
import com.github.auties00.cobalt.wire.linked.sync.mutation.MutationApplicationResult;
import com.github.auties00.cobalt.wire.linked.sync.SyncPatchType;
import com.github.auties00.cobalt.wire.linked.sync.action.payment.MerchantPaymentPartnerAction;
import com.github.auties00.cobalt.sync.crypto.DecryptedMutation;
import com.github.auties00.cobalt.telemetry.log.Log;

import java.lang.System.Logger.Level;

/**
 * Handles the {@code merchant_payment_partner} app-state sync action, which
 * carries the SMB merchant's payment service provider for Brazil.
 *
 * <p>The action is registered so the {@link SyncPatchType#REGULAR_LOW}
 * collection recognises it, but every mutation is reported as
 * {@link MutationApplicationResult#unsupported()} and nothing is persisted.
 * The mutation index has no variable parts and is always
 * {@snippet :
 *     ["merchant_payment_partner"]
 * }
 */
@WhatsAppWebModule(moduleName = "WAWebMerchantPaymentPartnerSync")
public final class MerchantPaymentPartnerHandler implements WebAppStateActionHandler {
    /**
     * The logger for {@link MerchantPaymentPartnerHandler}.
     */
    private static final System.Logger LOGGER = Log.get(MerchantPaymentPartnerHandler.class);

    /**
     * Constructs the singleton merchant-payment-partner handler.
     *
     * <p>The sync handler registry instantiates this type exactly once.
     */
    @WhatsAppWebExport(moduleName = "WAWebMerchantPaymentPartnerSync", exports = "default", adaptation = WhatsAppAdaptation.ADAPTED)
    public MerchantPaymentPartnerHandler() {

    }

    /**
     * {@inheritDoc}
     */
    @Override
    @WhatsAppWebExport(moduleName = "WAWebMerchantPaymentPartnerSync", exports = "default", adaptation = WhatsAppAdaptation.DIRECT)
    public String actionName() {
        return MerchantPaymentPartnerAction.ACTION_NAME;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @WhatsAppWebExport(moduleName = "WAWebMerchantPaymentPartnerSync", exports = "default", adaptation = WhatsAppAdaptation.DIRECT)
    public SyncPatchType collectionName() {
        return MerchantPaymentPartnerAction.COLLECTION_NAME;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @WhatsAppWebExport(moduleName = "WAWebMerchantPaymentPartnerSync", exports = "default", adaptation = WhatsAppAdaptation.DIRECT)
    public int version() {
        return MerchantPaymentPartnerAction.ACTION_VERSION;
    }

    /**
     * {@inheritDoc}
     *
     * <p>Every mutation is reported as
     * {@link MutationApplicationResult#unsupported()}. The SMB platform tag
     * ({@link ClientPlatformType#IOS_BUSINESS} /
     * {@link ClientPlatformType#ANDROID_BUSINESS}) only selects which reason is
     * logged.
     */
    @Override
    @WhatsAppWebExport(moduleName = "WAWebMerchantPaymentPartnerSync", exports = "default", adaptation = WhatsAppAdaptation.ADAPTED)
    public MutationApplicationResult applyMutation(LinkedWhatsAppClient client, DecryptedMutation.Trusted mutation) {
        var platform = client.store().accountStore().device().platform();
        if (platform != ClientPlatformType.IOS_BUSINESS && platform != ClientPlatformType.ANDROID_BUSINESS) {
            if (Log.DEBUG) LOGGER.log(Level.DEBUG, "merchant payment partner mutation unsupported, platform={0}", platform);
        } else {
            if (Log.DEBUG) LOGGER.log(Level.DEBUG, "merchant payment partner mutation unsupported");
        }
        return MutationApplicationResult.unsupported();
    }
}
