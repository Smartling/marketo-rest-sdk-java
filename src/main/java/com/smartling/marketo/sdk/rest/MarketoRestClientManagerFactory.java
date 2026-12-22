package com.smartling.marketo.sdk.rest;

import com.google.common.base.Preconditions;
import com.smartling.marketo.sdk.rest.transport.CacheableTokenProvider;
import com.smartling.marketo.sdk.rest.transport.BasicTokenProvider;
import com.smartling.marketo.sdk.rest.transport.JaxRsHttpCommandExecutor;
import com.smartling.marketo.sdk.rest.transport.TokenProvider;
import com.smartling.marketo.sdk.rest.transport.TransportClients;
import com.smartling.marketo.sdk.rest.transport.logging.JsonClientLoggingFilter;
import com.smartling.connectors.outboundhttp.GuardedDnsResolver;
import org.apache.http.conn.DnsResolver;

import jakarta.ws.rs.client.Client;


/**
 * Holds the HTTP client and its connection pool, so build one factory, share it, and close it when the application
 * stops. A factory built per call opens a new pool every time and keeps no connection for the next call.
 */
public class MarketoRestClientManagerFactory implements AutoCloseable {
    private static final TokenProvider TOKEN_PROVIDER = new CacheableTokenProvider(new BasicTokenProvider());

    private final Client client;
    private final RetryPolicy retryPolicy;

    private MarketoRestClientManagerFactory(Client client, RetryPolicy retryPolicy) {
        this.client = client;
        this.retryPolicy = retryPolicy;
    }

    public MarketoRestClientManager create(String identityUrl, String restUrl, String clientId, String clientSecret) {
        Preconditions.checkNotNull(identityUrl, "Identity URL is empty");
        Preconditions.checkNotNull(restUrl, "REST endpoint URL is empty");
        Preconditions.checkNotNull(clientId, "Client ID is empty");
        Preconditions.checkNotNull(clientSecret, "Client secret is empty");
        JaxRsHttpCommandExecutor executor = new JaxRsHttpCommandExecutor(identityUrl, restUrl, clientId, clientSecret, TOKEN_PROVIDER, client);
        return new MarketoRestClientManager(new RetryingHttpCommandExecutor(executor, retryPolicy));
    }

    /** Closes the HTTP client and its pooled connections. Managers created by this factory stop working. */
    @Override
    public void close() {
        client.close();
    }

    public static final class Builder {
        private int connectionTimeout;
        private int socketReadTimeout;
        private RetryPolicy retryPolicy = RetryPolicy.NONE;
        private JsonClientLoggingFilter loggingFilter;
        private DnsResolver dnsResolver = new GuardedDnsResolver();

        public Builder withLoggingFilter(JsonClientLoggingFilter loggingFilter) {
            this.loggingFilter = loggingFilter;
            return this;
        }

        public Builder withConnectionTimeout(int connectionTimeout) {
            this.connectionTimeout = connectionTimeout;
            return this;
        }

        public Builder withSocketReadTimeout(int socketReadTimeout) {
            this.socketReadTimeout = socketReadTimeout;
            return this;
        }

        public Builder withRetryPolicy(RetryPolicy retryPolicy) {
            this.retryPolicy = Preconditions.checkNotNull(retryPolicy, "Retry Policy can not be null");
            return this;
        }

        /**
         * Replaces the resolver that decides which addresses the client may connect to. The default refuses hosts that
         * resolve to loopback, private, link-local, CGNAT and other non-public addresses, and the connection goes to
         * the addresses the resolver returned, with no second lookup. Meant for tests that call a server on localhost;
         * production code keeps the default.
         */
        public Builder withDnsResolver(DnsResolver dnsResolver) {
            this.dnsResolver = Preconditions.checkNotNull(dnsResolver, "DNS resolver can not be null");
            return this;
        }

        public MarketoRestClientManagerFactory build() {
            return new MarketoRestClientManagerFactory(TransportClients.create(loggingFilter, connectionTimeout, socketReadTimeout, dnsResolver), retryPolicy);
        }

    }
}
