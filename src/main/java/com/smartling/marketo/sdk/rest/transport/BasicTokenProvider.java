package com.smartling.marketo.sdk.rest.transport;

import com.google.common.base.Preconditions;
import com.smartling.marketo.sdk.AuthenticationErrorException;
import com.smartling.marketo.sdk.MarketoApiException;

import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.time.LocalDateTime;

import static java.time.LocalDateTime.now;

public class BasicTokenProvider implements TokenProvider {

    static final byte APPROXIMATE_RESPONSE_TIME = 2;

    @Override
    public Token authenticate(ClientConnectionData client) throws MarketoApiException {
        Client wsClient = client.getWsClient();
        String clientId = client.getClientId();
        String clientSecret = client.getClientSecret();

        Response response;
        try {
            response = wsClient.target(client.getIdentityUrl()).path("/oauth/token")
                    .queryParam("grant_type", "client_credentials")
                    .queryParam("client_id", clientId)
                    .queryParam("client_secret", clientSecret)
                    .request(MediaType.APPLICATION_JSON_TYPE).get();
        } catch (ProcessingException e) {
            throw EgressRefusals.unwrap(e);
        }

        int status = response.getStatus();
        if (status >= 300 && status < 400) {
            response.close();
            throw new MarketoApiException(String.valueOf(status), "Redirect from the identity host is not followed");
        }

        AuthenticationResponse authenticationResponse = readBody(response, status);
        if (status == 200) {
            return extractToken(authenticationResponse);
        } else if (status == 401) {
            throw new AuthenticationErrorException(String.valueOf(status),
                    String.format("%s: %s", authenticationResponse.getError(), authenticationResponse.getErrorDescription()));
        } else {
            throw new MarketoApiException(String.valueOf(status),
                    String.format("%s: %s", authenticationResponse.getError(), authenticationResponse.getErrorDescription()));
        }
    }

    /** A gateway page, an empty body or anything that is not the token JSON is an API failure, not a crash. */
    private static AuthenticationResponse readBody(Response response, int status) throws MarketoApiException {
        AuthenticationResponse body;
        try {
            body = response.readEntity(AuthenticationResponse.class);
        } catch (ProcessingException e) {
            throw new MarketoApiException(String.valueOf(status), "Unreadable response from the identity host");
        }
        if (body == null) {
            throw new MarketoApiException(String.valueOf(status), "Empty response from the identity host");
        }
        return body;
    }

    private Token extractToken(AuthenticationResponse response) {

        long expirationInterval = response.getExpirationInterval();
        Preconditions.checkState(expirationInterval > 0, "Expiration interval should be > 0, but equal to %s", expirationInterval);

        LocalDateTime validDateTime = now().plusSeconds(expirationInterval).minusSeconds(APPROXIMATE_RESPONSE_TIME);
        return new Token(validDateTime, response.getAccessToken());
    }
}
