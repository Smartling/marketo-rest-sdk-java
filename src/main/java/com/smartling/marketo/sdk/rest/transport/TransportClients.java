package com.smartling.marketo.sdk.rest.transport;

import com.smartling.marketo.sdk.rest.transport.logging.JsonClientLoggingFilter;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.config.RegistryBuilder;
import org.apache.http.conn.DnsResolver;
import org.apache.http.conn.socket.ConnectionSocketFactory;
import org.apache.http.conn.socket.PlainConnectionSocketFactory;
import org.apache.http.conn.ssl.SSLConnectionSocketFactory;
import org.apache.http.impl.client.DefaultHttpRequestRetryHandler;
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager;
import org.glassfish.jersey.apache.connector.ApacheClientProperties;
import org.glassfish.jersey.apache.connector.ApacheConnectorProvider;
import org.glassfish.jersey.client.ClientConfig;
import org.glassfish.jersey.client.ClientProperties;
import org.glassfish.jersey.client.RequestEntityProcessing;
import org.glassfish.jersey.jackson.JacksonFeature;
import org.glassfish.jersey.logging.LoggingFeature;
import org.glassfish.jersey.media.multipart.MultiPartFeature;

import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientBuilder;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static java.util.logging.Level.INFO;
import static org.glassfish.jersey.logging.LoggingFeature.Verbosity.PAYLOAD_ANY;

/**
 * Builds the JAX-RS client every Marketo call goes through, the token call included.
 *
 * <p>Jersey's default connector (HttpURLConnection) resolves host names itself, so the SDK could neither check the
 * address it connects to nor stop it following redirects. This one uses Apache HttpClient: the connection manager takes
 * the {@link DnsResolver} given here, resolves a host once per connection and connects to the addresses it returned,
 * and redirects are off.
 */
public final class TransportClients {

    private static final int MAX_CONNECTIONS_TOTAL = 200;
    private static final int MAX_CONNECTIONS_PER_ROUTE = 20;
    // A connection is retired after this long, even a busy one, so that the host is resolved and checked again
    private static final long CONNECTION_TIME_TO_LIVE_MINUTES = 5;
    // How long a call waits for a free connection of its route when the caller set no connection timeout
    private static final int DEFAULT_CONNECTION_REQUEST_TIMEOUT_MILLIS = 30_000;

    private TransportClients() {
    }

    public static Client create(JsonClientLoggingFilter loggingFilter, int connectionTimeout, int socketReadTimeout, DnsResolver dnsResolver) {
        return create(loggingFilter, connectionTimeout, socketReadTimeout, dnsResolver, MAX_CONNECTIONS_PER_ROUTE);
    }

    static Client create(JsonClientLoggingFilter loggingFilter, int connectionTimeout, int socketReadTimeout, DnsResolver dnsResolver, int maxConnectionsPerRoute) {
        PoolingHttpClientConnectionManager connectionManager = new PoolingHttpClientConnectionManager(
                RegistryBuilder.<ConnectionSocketFactory>create()
                        .register("http", PlainConnectionSocketFactory.getSocketFactory())
                        .register("https", SSLConnectionSocketFactory.getSocketFactory())
                        .build(),
                null, null, dnsResolver, CONNECTION_TIME_TO_LIVE_MINUTES, TimeUnit.MINUTES);
        connectionManager.setMaxTotal(MAX_CONNECTIONS_TOTAL);
        connectionManager.setDefaultMaxPerRoute(maxConnectionsPerRoute);

        ClientConfig config = new ClientConfig()
                .connectorProvider(new ApacheConnectorProvider())
                .property(ApacheClientProperties.CONNECTION_MANAGER, connectionManager)
                // Marketo does not redirect. A 3xx would be followed to a host nobody checked, with the bearer token.
                .property(ClientProperties.FOLLOW_REDIRECTS, false)
                // The SDK has its own retry policy; a silent second attempt would repeat a write
                .property(ApacheClientProperties.RETRY_HANDLER, new DefaultHttpRequestRetryHandler(0, false))
                .property(ApacheClientProperties.DISABLE_COOKIES, true)
                // Without this a call waits for a free connection of its route for as long as it takes
                .property(ApacheClientProperties.REQUEST_CONFIG, RequestConfig.custom()
                        .setConnectionRequestTimeout(connectionTimeout > 0 ? connectionTimeout : DEFAULT_CONNECTION_REQUEST_TIMEOUT_MILLIS)
                        .build())
                // The Apache connector cannot send a multipart entity whose Content-Type (with its boundary) is set
                // while the entity is written, which is what streaming does; buffering sets it before the request goes
                .property(ClientProperties.REQUEST_ENTITY_PROCESSING, RequestEntityProcessing.BUFFERED);

        Client client = ClientBuilder.newClient(config)
                .register(JacksonFeature.class)
                .register(ObjectMapperProvider.class)
                .register(MultiPartFeature.class);

        if (loggingFilter == null) {
            client = client.register(new LoggingFeature(Logger.getLogger("PayloadLogger"), INFO, PAYLOAD_ANY, null));
        } else {
            client = client.register(loggingFilter);
        }

        client.property(ClientProperties.CONNECT_TIMEOUT, connectionTimeout);
        client.property(ClientProperties.READ_TIMEOUT, socketReadTimeout);

        return client;
    }
}
