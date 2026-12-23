package com.github.auties00.cobalt.wire.stanza.mex;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONException;
import com.alibaba.fastjson2.JSONObject;
import com.github.auties00.cobalt.meta.annotation.WhatsAppWebExport;
import com.github.auties00.cobalt.meta.annotation.WhatsAppWebModule;
import com.github.auties00.cobalt.meta.model.WhatsAppAdaptation;
import com.github.auties00.cobalt.stanza.model.Stanza;

import java.util.Optional;

/**
 * Describes the reason the relay gave for refusing a MEX operation.
 *
 * <p>The relay refuses an operation either with an {@code <error>} child on the IQ reply or with an {@code errors}
 * array in the JSON payload of an otherwise successful reply. Both carry a numeric code and a text.
 *
 * @param code the numeric error code
 * @param text the error text, empty when the relay omitted it
 */
@WhatsAppWebModule(moduleName = "WAWebMexRelayEnvironment")
public record MexError(int code, String text) {
    /**
     * The code reported when the relay lists errors without a code.
     */
    private static final int UNKNOWN_ERROR_CODE = 500;

    /**
     * Reads the error from the IQ reply to a MEX operation with a JSON payload.
     *
     * @implNote
     * This implementation selects among several listed errors as WA Web does: the one flagged {@code is_summary}, then
     * the first with an {@code error_code}, then the first of the list with code {@code 500}.
     *
     * @param stanza the IQ reply
     * @return the error, or {@link Optional#empty()} when the relay reported none
     */
    @WhatsAppWebExport(moduleName = "WAWebMexRelayEnvironment", exports = "parseFatalExtensionError",
            adaptation = WhatsAppAdaptation.ADAPTED)
    public static Optional<MexError> of(Stanza stanza) {
        var iqError = stanza.getChild("error").orElse(null);
        if (iqError != null) {
            return Optional.of(new MexError(
                    iqError.getAttributeAsInt("code", UNKNOWN_ERROR_CODE),
                    iqError.getAttributeAsString("text", "")));
        }

        return stanza.getChild("result")
                .flatMap(Stanza::toContentBytes)
                .map(MexError::parseErrors)
                .flatMap(MexError::select);
    }

    /**
     * Reads the {@code errors} array of a JSON payload.
     *
     * @param json the payload bytes
     * @return the array, or {@code null} when the payload has none or is not a JSON object
     */
    private static JSONArray parseErrors(byte[] json) {
        try {
            var payload = JSON.parseObject(json);
            return payload == null ? null : payload.getJSONArray("errors");
        } catch (JSONException exception) {
            return null;
        }
    }

    /**
     * Selects the error that describes the refusal.
     *
     * @param errors the listed errors
     * @return the selected error, or {@link Optional#empty()} when the list is empty
     */
    private static Optional<MexError> select(JSONArray errors) {
        JSONObject coded = null;
        for (var i = 0; i < errors.size(); i++) {
            var error = errors.getJSONObject(i);
            var extensions = error.getJSONObject("extensions");
            if (extensions == null) {
                continue;
            }
            if (extensions.getBooleanValue("is_summary")) {
                return Optional.of(convert(error));
            }
            if (coded == null && extensions.get("error_code") != null) {
                coded = error;
            }
        }
        if (coded != null) {
            return Optional.of(convert(coded));
        }
        return errors.isEmpty() ? Optional.empty() : Optional.of(convert(errors.getJSONObject(0)));
    }

    /**
     * Converts one listed error.
     *
     * @param error the JSON error
     * @return the converted error
     */
    private static MexError convert(JSONObject error) {
        var extensions = error.getJSONObject("extensions");
        var code = extensions == null ? null : extensions.getInteger("error_code");
        var message = error.getString("message");
        return new MexError(code == null ? UNKNOWN_ERROR_CODE : code, message == null ? "" : message);
    }
}
