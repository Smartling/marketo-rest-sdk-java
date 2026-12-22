package com.smartling.marketo.sdk.rest.transport;

import com.github.tomakehurst.wiremock.junit.WireMockRule;
import com.smartling.marketo.sdk.MarketoApiException;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExpectedException;
import org.junit.runner.RunWith;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnitRunner;

import jakarta.ws.rs.ProcessingException;


import static java.time.LocalDateTime.now;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class CacheableTokenProviderTest extends BaseTransportTest {

    private static final String ACCESS_TOKEN = "accessToken";

    private ClientConnectionData clientConnectionData = getClientConnectionData(CLIENT_ID);

    @Rule
    public final WireMockRule wireMockRule = new WireMockRule(PORT);

    @Rule
    public final ExpectedException thrown = ExpectedException.none();

    private BasicTokenProvider basicTokenProvider = mock(BasicTokenProvider.class);

    private CacheableTokenProvider testedInstance;

    @Before
    public void setUp() throws Exception {
        testedInstance = new CacheableTokenProvider(basicTokenProvider);
        when(basicTokenProvider.authenticate(clientConnectionData)).thenReturn(new Token(now().plusHours(1), ACCESS_TOKEN));
    }

    @Test
    public void shouldCallBasicTokenProviderAuthenticateOnceForOneClient() throws Exception {

        Token token = testedInstance.authenticate(clientConnectionData);
        Token token2 = testedInstance.authenticate(clientConnectionData);

        Mockito.verify(basicTokenProvider, times(1)).authenticate(clientConnectionData);

        assertThat(token.getAccessToken()).isEqualTo(token2.getAccessToken());
    }

    @Test
    public void shouldCallBasicTokenProviderAuthenticateEachTimeForNewClient() throws Exception {
        String anotherToken = "accessToken2";
        String anotherClient = "anotherClient";
        ClientConnectionData anotherClientConnectionData = getClientConnectionData(anotherClient);
        when(basicTokenProvider.authenticate(anotherClientConnectionData)).thenReturn(new Token(now().plusHours(1), anotherToken));

        testedInstance.authenticate(clientConnectionData);
        testedInstance.authenticate(anotherClientConnectionData);

        Mockito.verify(basicTokenProvider, times(1)).authenticate(clientConnectionData);
        Mockito.verify(basicTokenProvider, times(1)).authenticate(anotherClientConnectionData);
    }

    @Test
    public void shouldHandleMarketoException() throws Exception {

        when(basicTokenProvider.authenticate(clientConnectionData)).thenThrow(new MarketoApiException("401", "unauthorized: Error!"));

        thrown.expect(MarketoApiException.class);
        thrown.expectMessage("unauthorized: Error!");
        thrown.expect(exceptionWithCode("401"));

        testedInstance.authenticate(clientConnectionData);
    }

    @Test
    public void shouldHandleOtherException() throws Exception {

        when(basicTokenProvider.authenticate(clientConnectionData)).thenThrow(new ProcessingException("Socket timeout exception"));

        thrown.expect(ProcessingException.class);
        thrown.expectMessage("Socket timeout exception");

        testedInstance.authenticate(clientConnectionData);
    }

    @Test
    public void tokenShouldBeInvalidatedAndLoadedAgainIfTokenIsNotValid() throws Exception {

        String anotherToken = "anotherToken";
        when(basicTokenProvider.authenticate(clientConnectionData))
                .thenReturn(new Token(now().minusMinutes(1), ACCESS_TOKEN))
                .thenReturn(new Token(now().plusHours(1), anotherToken));

        testedInstance.authenticate(clientConnectionData);

        verify(basicTokenProvider, times(2)).authenticate(clientConnectionData);

    }


    @Test
    public void shouldNotShareATokenBetweenTwoSecretsUsedWithTheSameClientId() throws Exception {
        ClientConnectionData otherTenant = new ClientConnectionData(clientConnectionData.getWsClient(), IDENTITY_URL, CLIENT_ID, "another_secret");
        when(basicTokenProvider.authenticate(otherTenant)).thenReturn(new Token(now().plusHours(1), "otherToken"));

        Token first = testedInstance.authenticate(clientConnectionData);
        Token second = testedInstance.authenticate(otherTenant);

        assertThat(first.getAccessToken()).isEqualTo(ACCESS_TOKEN);
        assertThat(second.getAccessToken()).isEqualTo("otherToken");
        verify(basicTokenProvider, times(1)).authenticate(clientConnectionData);
        verify(basicTokenProvider, times(1)).authenticate(otherTenant);
    }

    @Test
    public void shouldNotShareATokenBetweenTwoIdentityHostsUsedWithTheSameCredentials() throws Exception {
        ClientConnectionData otherHost = new ClientConnectionData(clientConnectionData.getWsClient(), "https://other.mktorest.com/identity", CLIENT_ID, CLIENT_SECRET);
        when(basicTokenProvider.authenticate(otherHost)).thenReturn(new Token(now().plusHours(1), "otherToken"));

        testedInstance.authenticate(clientConnectionData);
        Token second = testedInstance.authenticate(otherHost);

        assertThat(second.getAccessToken()).isEqualTo("otherToken");
        verify(basicTokenProvider, times(1)).authenticate(otherHost);
    }

    @Test
    public void shouldShareATokenBetweenTwoClientsOfTheSameTenant() throws Exception {
        ClientConnectionData sameTenant = new ClientConnectionData(clientConnectionData.getWsClient(), IDENTITY_URL, CLIENT_ID, CLIENT_SECRET);

        testedInstance.authenticate(clientConnectionData);
        testedInstance.authenticate(sameTenant);

        verify(basicTokenProvider, times(1)).authenticate(clientConnectionData);
        Mockito.verify(basicTokenProvider, Mockito.never()).authenticate(sameTenant);
    }

    @Test
    public void shouldKeepTheClientSecretOutOfTheCacheKey() {
        assertThat(clientConnectionData.getCacheKey()).doesNotContain(CLIENT_SECRET).doesNotContain(CLIENT_ID).hasSize(64);
    }
}
