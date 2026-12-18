package com.smartling.marketo.sdk.rest;

import com.github.tomakehurst.wiremock.junit.WireMockRule;
import com.smartling.connectors.outboundhttp.InvalidHostException;
import org.apache.http.impl.conn.SystemDefaultDnsResolver;
import org.junit.Rule;
import org.junit.Test;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class MarketoRestClientManagerEgressTest {

    @Rule
    public final WireMockRule server = new WireMockRule(wireMockConfig().dynamicPort());

    @Test
    public void theDefaultFactoryRefusesAMarketoUrlThatResolvesToLoopbackBeforeAnyRequestIsSent() {
        server.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(200)));
        MarketoRestClientManager manager = new MarketoRestClientManagerFactory.Builder().build()
                .create(url("/identity"), url("/rest"), "egress-default", "secret");

        assertThatThrownBy(() -> manager.getMarketoEmailTemplateClient().getEmailTemplateById(1))
                .isInstanceOf(InvalidHostException.class);

        assertThat(server.getAllServeEvents()).isEmpty();
    }

    @Test
    public void aFactoryGivenAnUnguardedResolverReachesTheServer() throws Exception {
        server.stubFor(any(urlPathEqualTo("/identity/oauth/token")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"access_token\": \"token\", \"expires_in\": 3600}")));
        server.stubFor(any(urlPathEqualTo("/rest/asset/v1/emailTemplate/1.json")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"success\": true, \"result\": [{\"id\": 1, \"name\": \"t\"}]}")));
        MarketoRestClientManager manager = new MarketoRestClientManagerFactory.Builder()
                .withDnsResolver(SystemDefaultDnsResolver.INSTANCE).build()
                .create(url("/identity"), url("/rest"), "egress-unguarded", "secret");

        assertThat(manager.getMarketoEmailTemplateClient().getEmailTemplateById(1).getId()).isEqualTo(1);
    }

    @Test
    public void aClosedFactoryReleasesItsClientAndItsManagersSendNothingMore() {
        server.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(200)));
        MarketoRestClientManagerFactory factory = new MarketoRestClientManagerFactory.Builder()
                .withDnsResolver(SystemDefaultDnsResolver.INSTANCE).build();
        MarketoRestClientManager manager = factory.create(url("/identity"), url("/rest"), "egress-closed", "secret");

        factory.close();

        assertThatThrownBy(() -> manager.getMarketoEmailTemplateClient().getEmailTemplateById(1))
                .isInstanceOf(IllegalStateException.class);
        assertThat(server.getAllServeEvents()).isEmpty();
    }

    private String url(String path) {
        return "http://localhost:" + server.port() + path;
    }
}
