package com.smartling.marketo.sdk.rest.transport;

import jakarta.ws.rs.client.Client;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

class ClientConnectionData {
    private final Client wsClient;
    private final String identityUrl;
    private final String clientId;
    private final String clientSecret;

    ClientConnectionData(Client wsClient, String identityUrl, String clientId, String clientSecret) {
        this.wsClient = wsClient;
        this.identityUrl = identityUrl;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
    }

    Client getWsClient() {
        return wsClient;
    }

    String getIdentityUrl() {
        return identityUrl;
    }

    String getClientId() {
        return clientId;
    }

    String getClientSecret() {
        return clientSecret;
    }

    /**
     * Identifies the tenant a token belongs to: the identity host and the credentials, so that a token cached for one
     * tenant is never handed to a caller that names another identity host or presents another secret under the same
     * client id. The secret is hashed, it is not kept in the cache.
     */
    String getCacheKey() {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String part : new String[]{identityUrl, clientId, clientSecret}) {
                byte[] bytes = String.valueOf(part).getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
                digest.update(bytes);
            }
            return String.format("%064x", new BigInteger(1, digest.digest()));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
