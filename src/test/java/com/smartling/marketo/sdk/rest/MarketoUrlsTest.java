package com.smartling.marketo.sdk.rest;

import com.smartling.connectors.outboundhttp.InvalidHostException;
import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class MarketoUrlsTest {

    private static final String[] REFUSED_HOSTS = {
            // not Marketo
            "evil.example", "mktorest.com", "evil.com/mktorest.com", "123-abc-456.mktorest.com.evil.example",
            "123-abc-456.mktorest.com.", "123-abc-456-mktorest.com", "123-abc-456.mktorest.co", "123-abc-456.mktorest.net",
            // extra dots and labels
            ".mktorest.com", "..mktorest.com", "a..mktorest.com", "a.b.mktorest.com", "-a.mktorest.com", "a-.mktorest.com",
            // authority tricks
            "123-abc-456.mktorest.com@evil.example", "evil.example@123-abc-456.mktorest.com", "user:pass@123-abc-456.mktorest.com",
            "evil.example\\@123-abc-456.mktorest.com", "evil.example#@123-abc-456.mktorest.com",
            "evil.example?@123-abc-456.mktorest.com", "evil.example%40123-abc-456.mktorest.com",
            "123-abc-456.mktorest.com%2eevil.example", "123-abc-456.mktorest.com%00.evil.example",
            // ports
            "123-abc-456.mktorest.com:443", "123-abc-456.mktorest.com:8443", "123-abc-456.mktorest.com:",
            // IP literals
            "127.0.0.1", "169.254.169.254", "10.0.0.1", "[::1]", "[::ffff:10.0.0.1]", "2130706433", "0x7f.1", "127.1",
            // other
            "localhost", "123-abc-456.mktorest.com\n.evil.example", "123 abc.mktorest.com", ""
    };

    @Test
    public void shouldAcceptAMarketoInstanceAndReturnItsCanonicalForm() {
        assertThat(MarketoUrls.requireValidIdentityUrl("https://123-ABC-456.mktorest.com/identity")).isEqualTo("https://123-abc-456.mktorest.com/identity");
        assertThat(MarketoUrls.requireValidIdentityUrl("  https://123-abc-456.mktorest.com/identity/ ")).isEqualTo("https://123-abc-456.mktorest.com/identity");
        assertThat(MarketoUrls.requireValidRestUrl("https://123-abc-456.mktorest.com/rest")).isEqualTo("https://123-abc-456.mktorest.com/rest");
        assertThat(MarketoUrls.requireValidRestUrl("https://123-abc-456.mktorest.com/rest/")).isEqualTo("https://123-abc-456.mktorest.com/rest");
    }

    @Test
    public void shouldRefuseEveryHostThatIsNotAMarketoInstance() {
        for (String host : REFUSED_HOSTS) {
            assertRefused(() -> MarketoUrls.requireValidIdentityUrl("https://" + host + "/identity"), host);
            assertRefused(() -> MarketoUrls.requireValidRestUrl("https://" + host + "/rest"), host);
        }
    }

    @Test
    public void shouldRefuseASchemeThatIsNotHttps() {
        for (String url : new String[]{"http://123-abc-456.mktorest.com/rest", "HTTP://123-abc-456.mktorest.com/rest",
                "ftp://123-abc-456.mktorest.com/rest", "//123-abc-456.mktorest.com/rest", "123-abc-456.mktorest.com/rest",
                "https:123-abc-456.mktorest.com/rest", "https:/123-abc-456.mktorest.com/rest", "https:///123-abc-456.mktorest.com/rest",
                "https:\\\\123-abc-456.mktorest.com/rest", "javascript:alert(1)", "file:///etc/passwd"}) {
            assertRefused(() -> MarketoUrls.requireValidRestUrl(url), url);
        }
    }

    @Test
    public void shouldRefuseAPathQueryOrFragmentThatIsNotThePlainEndpoint() {
        for (String suffix : new String[]{"", "/", "/identity", "/rest/x", "/rest/../identity", "/rest/..", "/rest//", "/rest;a=b",
                "/rest?a=b", "/rest#x", "/rest%2f", "/%72est", "/rest%00", "/rest\\", "/rest ", "/REST/x", "/rest?", "/rest#"}) {
            if (suffix.equals("/rest ")) {
                continue; // trailing white space is trimmed, as it is when a user pastes the URL
            }
            assertRefused(() -> MarketoUrls.requireValidRestUrl("https://123-abc-456.mktorest.com" + suffix), suffix);
        }
        assertRefused(() -> MarketoUrls.requireValidIdentityUrl("https://123-abc-456.mktorest.com/rest"), "identity with the rest path");
        assertRefused(() -> MarketoUrls.requireValidIdentityUrl("https://123-abc-456.mktorest.com/identity?x=1"), "identity query");
    }

    @Test
    public void shouldRefuseNull() {
        assertRefused(() -> MarketoUrls.requireValidRestUrl(null), "null");
        assertRefused(() -> MarketoUrls.requireValidIdentityUrl(null), "null");
    }

    @Test
    public void theRefusalCarriesAFixedMessageThatDoesNotEchoTheValue() {
        assertThatThrownBy(() -> MarketoUrls.requireValidRestUrl("https://secret-token@evil.example/rest"))
                .isInstanceOfSatisfying(InvalidHostException.class, e -> assertThat(e.getMessage())
                        .isEqualTo("Invalid Marketo URL")
                        .doesNotContain("secret-token"));
    }

    private static void assertRefused(Runnable check, String what) {
        assertThatThrownBy(check::run).as(what).isInstanceOf(InvalidHostException.class);
    }
}
