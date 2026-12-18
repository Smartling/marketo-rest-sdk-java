package com.smartling.marketo.sdk.rest.transport;

import com.github.tomakehurst.wiremock.junit.WireMockRule;
import com.smartling.connectors.outboundhttp.GuardedDnsResolver;
import com.smartling.connectors.outboundhttp.InvalidHostException;
import com.smartling.marketo.sdk.MarketoApiException;
import com.smartling.marketo.sdk.rest.Command;
import org.apache.http.conn.DnsResolver;
import org.apache.http.impl.conn.SystemDefaultDnsResolver;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import jakarta.ws.rs.RedirectionException;
import jakarta.ws.rs.client.Client;
import java.lang.reflect.Type;
import java.net.InetAddress;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

public class EgressGuardTest {

    private static final String[] METHODS = {"GET", "POST", "MULTIPART", "JSON_POST"};

    private static final String[] INTERNAL_HOSTS = {
            "127.0.0.1", "127.255.255.254", "[::1]", "10.0.0.1", "10.255.255.255", "172.16.0.1", "172.31.255.255",
            "192.168.0.1", "192.168.255.255", "169.254.169.254", "169.254.170.2", "100.64.0.1", "100.127.255.254",
            "[fc00::1]", "[fd12:3456:789a::1]", "[fe80::1]", "[::ffff:127.0.0.1]", "[::ffff:10.0.0.1]",
            "[::ffff:169.254.169.254]", "0.0.0.0"
    };

    private static final String[] INTERNAL_ADDRESSES = {
            "127.0.0.1", "10.0.0.1", "172.16.0.1", "192.168.1.1", "169.254.169.254", "169.254.170.2", "100.64.0.1",
            "::1", "fc00::1", "fe80::1", "::ffff:10.0.0.1"
    };

    @Rule
    public final WireMockRule server = new WireMockRule(wireMockConfig().dynamicPort());

    @Rule
    public final WireMockRule elsewhere = new WireMockRule(wireMockConfig().dynamicPort());

    private final TokenProvider tokenProvider = clientConnectionData -> new Token(LocalDateTime.now().plusHours(1), "token");

    private final List<Client> clients = new CopyOnWriteArrayList<>();

    @Before
    public void serveEverything() {
        server.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                .withBody("{\"success\": true, \"result\": []}")));
        elsewhere.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                .withBody("{\"success\": true, \"result\": []}")));
    }

    @After
    public void closeClients() {
        clients.forEach(Client::close);
    }

    @Test
    public void everyCommandTransportIsRefusedForAHostThatResolvesToLoopback() {
        JaxRsHttpCommandExecutor executor = executor(guarded(), restUrl("localhost"));

        for (String method : METHODS) {
            assertThatThrownBy(() -> executor.execute(command(method)))
                    .as(method)
                    .isInstanceOf(InvalidHostException.class);
        }

        assertThat(server.getAllServeEvents()).isEmpty();
    }

    @Test
    public void theTokenCallIsRefusedForAHostThatResolvesToLoopback() {
        ClientConnectionData data = new ClientConnectionData(guarded(), "http://localhost:" + server.port() + "/identity", "id", "secret");

        assertThatThrownBy(() -> new BasicTokenProvider().authenticate(data)).isInstanceOf(InvalidHostException.class);

        assertThat(server.getAllServeEvents()).isEmpty();
    }

    @Test
    public void everyInternalAddressGivenAsALiteralIsRefusedBeforeAnyRequestIsSent() {
        for (String host : INTERNAL_HOSTS) {
            JaxRsHttpCommandExecutor executor = executor(guarded(), restUrl(host));
            try {
                executor.execute(command("GET"));
                fail("a call to " + host + " was not refused");
            } catch (InvalidHostException expected) {
                // refused
            } catch (Exception other) {
                fail("a call to " + host + " failed with " + other);
            }
        }

        assertThat(server.getAllServeEvents()).isEmpty();
    }

    @Test
    public void aNameThatResolvesToAnInternalAddressIsRefusedForEveryTransport() throws Exception {
        for (String address : INTERNAL_ADDRESSES) {
            InetAddress resolved = InetAddress.getByName(address);
            JaxRsHttpCommandExecutor executor = executor(client(new GuardedDnsResolver(host -> new InetAddress[]{resolved})), restUrl("tenant.example.test"));

            for (String method : METHODS) {
                assertThatThrownBy(() -> executor.execute(command(method)))
                        .as(address + " " + method)
                        .isInstanceOf(InvalidHostException.class);
            }
        }

        assertThat(server.getAllServeEvents()).isEmpty();
    }

    @Test
    public void aNameThatAnswersWithAPublicAndAnInternalAddressIsRefusedAsAWhole() throws Exception {
        InetAddress[] mixed = {InetAddress.getByName("93.184.216.34"), InetAddress.getByName("10.0.0.1")};
        JaxRsHttpCommandExecutor executor = executor(client(new GuardedDnsResolver(host -> mixed)), restUrl("tenant.example.test"));

        assertThatThrownBy(() -> executor.execute(command("GET"))).isInstanceOf(InvalidHostException.class);
    }

    @Test
    public void theConnectionGoesToTheFirstAnswerAndTheSecondIsNeverAsked() throws Exception {
        List<String> lookups = new CopyOnWriteArrayList<>();
        InetAddress[][] answers = {{InetAddress.getByName("127.0.0.1")}, {InetAddress.getByName("10.0.0.1")}};
        DnsResolver rebinding = host -> {
            lookups.add(host);
            return answers[Math.min(lookups.size(), answers.length) - 1];
        };
        JaxRsHttpCommandExecutor executor = executor(client(rebinding), restUrl("rebinding.example.test"));

        executor.execute(command("GET"));

        assertThat(lookups).containsExactly("rebinding.example.test");
        assertThat(server.getAllServeEvents()).hasSize(1);
    }

    @Test
    public void aRedirectToAnotherHostIsNotFollowed() {
        server.stubFor(any(urlPathEqualTo("/rest/x")).willReturn(aResponse().withStatus(302)
                .withHeader("Location", "http://127.0.0.1:" + elsewhere.port() + "/rest/x")));
        JaxRsHttpCommandExecutor executor = executor(client(SystemDefaultDnsResolver.INSTANCE), restUrl("localhost"));

        for (String method : METHODS) {
            assertThatThrownBy(() -> executor.execute(command(method))).as(method).isInstanceOf(RedirectionException.class);
        }

        assertThat(server.getAllServeEvents()).extracting(e -> e.getRequest().getMethod() + " " + e.getRequest().getUrl()).hasSize(METHODS.length);
        assertThat(elsewhere.getAllServeEvents()).isEmpty();
    }

    @Test
    public void aRedirectOnTheTokenCallIsNotFollowed() {
        server.stubFor(any(urlPathEqualTo("/identity/oauth/token")).willReturn(aResponse().withStatus(302)
                .withHeader("Location", "http://127.0.0.1:" + elsewhere.port() + "/identity/oauth/token")));
        ClientConnectionData data = new ClientConnectionData(client(SystemDefaultDnsResolver.INSTANCE), "http://localhost:" + server.port() + "/identity", "id", "secret");

        assertThatThrownBy(() -> new BasicTokenProvider().authenticate(data)).isInstanceOf(MarketoApiException.class);

        assertThat(server.getAllServeEvents()).hasSize(1);
        assertThat(elsewhere.getAllServeEvents()).isEmpty();
    }

    @Test
    public void everyCommandTransportReachesAServerThroughTheSameClientWithItsBodyIntact() throws Exception {
        JaxRsHttpCommandExecutor executor = executor(client(SystemDefaultDnsResolver.INSTANCE), restUrl("localhost"));

        for (String method : METHODS) {
            executor.execute(command(method));
        }

        List<com.github.tomakehurst.wiremock.verification.LoggedRequest> requests = server.findAll(com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor(anyUrl()));
        assertThat(requests).hasSize(METHODS.length);
        assertThat(requests).extracting(r -> r.getMethod().getName()).containsExactlyInAnyOrder("GET", "POST", "POST", "POST");
        assertThat(requests).allSatisfy(r -> assertThat(r.getHeader("Authorization")).isEqualTo("Bearer token"));
        com.github.tomakehurst.wiremock.verification.LoggedRequest multipart = requests.stream()
                .filter(r -> String.valueOf(r.getHeader("Content-Type")).startsWith("multipart/form-data")).findFirst()
                .orElseThrow(() -> new AssertionError("no multipart request"));
        assertThat(multipart.getHeader("Content-Type")).contains("boundary=");
        assertThat(multipart.getBodyAsString()).contains("name=\"name\"").contains("value");
        assertThat(requests).anySatisfy(r -> assertThat(r.getHeader("Content-Type")).startsWith("application/json"));
        assertThat(requests).anySatisfy(r -> assertThat(r.getHeader("Content-Type")).startsWith("application/x-www-form-urlencoded"));
    }

    private Client guarded() {
        return client(new GuardedDnsResolver());
    }

    private Client client(DnsResolver dnsResolver) {
        Client client = TransportClients.create(null, 2_000, 2_000, dnsResolver);
        clients.add(client);
        return client;
    }

    private JaxRsHttpCommandExecutor executor(Client client, String restUrl) {
        return new JaxRsHttpCommandExecutor("http://localhost:" + server.port() + "/identity", restUrl, "id", "secret", tokenProvider, client);
    }

    private String restUrl(String host) {
        return "http://" + host + ":" + server.port() + "/rest";
    }

    private static Command<Object> command(String method) {
        return new Command<Object>() {
            @Override
            public String getPath() {
                return "/x";
            }

            @Override
            public String getMethod() {
                return method;
            }

            @Override
            public Type getResultType() {
                return Object.class;
            }

            @Override
            public Map<String, Object> getParameters() {
                return Collections.<String, Object>singletonMap("name", "value");
            }

            @Override
            public Object getBody() {
                return "JSON_POST".equals(method) ? Collections.singletonMap("key", "value") : null;
            }
        };
    }
}
