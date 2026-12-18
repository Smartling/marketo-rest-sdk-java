package com.smartling.marketo.sdk.rest.transport;

import com.smartling.connectors.outboundhttp.InvalidHostException;

import jakarta.ws.rs.ProcessingException;

final class EgressRefusals {

    private EgressRefusals() {
    }

    /**
     * Jersey wraps what the connector throws in a {@link ProcessingException}. A refusal by the address guard is not a
     * transport failure the caller can retry or map to an API error, so it is rethrown as itself.
     */
    static ProcessingException unwrap(ProcessingException e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof InvalidHostException) {
                throw (InvalidHostException) cause;
            }
        }
        return e;
    }
}
