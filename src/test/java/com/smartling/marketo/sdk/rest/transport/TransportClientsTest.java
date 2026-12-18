package com.smartling.marketo.sdk.rest.transport;

import com.github.tomakehurst.wiremock.junit.WireMockRule;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.core.Response;
import org.apache.http.conn.ConnectionPoolTimeoutException;
import org.apache.http.impl.conn.SystemDefaultDnsResolver;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;

import java.net.SocketTimeoutException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class TransportClientsTest {

    @Rule
    public final WireMockRule server = new WireMockRule(wireMockConfig().dynamicPort());

    private Client client;

    @After
    public void closeClient() {
        if (client != null) {
            client.close();
        }
    }

    @Test
    public void aCallWaitsForAFreeConnectionOnlyAsLongAsTheConnectionTimeout() throws Exception {
        server.stubFor(get(urlPathEqualTo("/slow")).willReturn(aResponse().withStatus(200).withFixedDelay(3_000)));
        client = TransportClients.create(null, 500, 10_000, SystemDefaultDnsResolver.INSTANCE, 1);
        CompletableFuture<Integer> holdsTheOnlyConnection = CompletableFuture.supplyAsync(() -> statusOf(client));
        waitUntilTheServerHasTheRequest();

        long started = System.nanoTime();
        assertThatThrownBy(() -> client.target(url()).request().get())
                .isInstanceOf(ProcessingException.class)
                .hasRootCauseInstanceOf(ConnectionPoolTimeoutException.class);
        long waitedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

        assertThat(waitedMillis).isLessThan(2_500);
        assertThat(holdsTheOnlyConnection.get(10, TimeUnit.SECONDS)).isEqualTo(200);
    }

    @Test
    public void theReadTimeoutStillAppliesNextToTheLeaseTimeout() {
        server.stubFor(get(urlPathEqualTo("/slow")).willReturn(aResponse().withStatus(200).withFixedDelay(3_000)));
        client = TransportClients.create(null, 500, 500, SystemDefaultDnsResolver.INSTANCE);

        assertThatThrownBy(() -> client.target(url()).request().get())
                .isInstanceOf(ProcessingException.class)
                .hasRootCauseInstanceOf(SocketTimeoutException.class);
    }

    @Test
    public void aCallWithNoConnectionTimeoutStillGetsAConnection() {
        server.stubFor(get(urlPathEqualTo("/slow")).willReturn(aResponse().withStatus(200)));
        client = TransportClients.create(null, 0, 0, SystemDefaultDnsResolver.INSTANCE);

        assertThat(statusOf(client)).isEqualTo(200);
    }

    private int statusOf(Client client) {
        try (Response response = client.target(url()).request().get()) {
            return response.getStatus();
        }
    }

    private String url() {
        return "http://localhost:" + server.port() + "/slow";
    }

    private void waitUntilTheServerHasTheRequest() throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (server.getAllServeEvents().isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        assertThat(server.getAllServeEvents()).isNotEmpty();
    }
}
