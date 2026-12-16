package com.smartling.marketo.sdk.rest;

import com.smartling.connectors.outboundhttp.InvalidHostException;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks the identity URL and the REST URL a Marketo connection is configured with, before they are saved or used to
 * test a connection.
 *
 * <p>Both must be the https URL of a Marketo instance: {@code https://<munchkin id>.mktorest.com/identity} and
 * {@code https://<munchkin id>.mktorest.com/rest}. No user info, no port, no query, no fragment, one host label under
 * {@code mktorest.com}. The check is on the text of the URL; it does not resolve the host. What the host resolves to is
 * checked every time the client connects (see {@link MarketoRestClientManagerFactory.Builder#withDnsResolver}).
 *
 * <p>The URL is not parsed by {@link java.net.URI}: its handling of {@code @}, {@code \}, {@code #} and percent
 * escapes differs from other parsers', and that difference is what an authority-confusion URL relies on. The whole
 * string has to match, so anything that is not plainly the expected form is refused.
 */
public final class MarketoUrls {

    /** The fixed text every refusal carries; it never contains part of the rejected value. */
    public static final String INVALID_URL_MESSAGE = "Invalid Marketo URL";

    private static final String HOST = "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.mktorest\\.com";
    private static final Pattern IDENTITY = Pattern.compile("^https://(" + HOST + ")/identity/?$");
    private static final Pattern REST = Pattern.compile("^https://(" + HOST + ")/rest/?$");
    private static final int MAX_REPORTED_LENGTH = 200;

    private MarketoUrls() {
    }

    /**
     * @return the identity URL in its canonical form, {@code https://<host>/identity}
     * @throws InvalidHostException if the URL is not the identity URL of a Marketo instance
     */
    public static String requireValidIdentityUrl(String url) {
        return require(IDENTITY, url, "/identity");
    }

    /**
     * @return the REST URL in its canonical form, {@code https://<host>/rest}
     * @throws InvalidHostException if the URL is not the REST URL of a Marketo instance
     */
    public static String requireValidRestUrl(String url) {
        return require(REST, url, "/rest");
    }

    private static String require(Pattern pattern, String url, String path) {
        Matcher matcher = url == null ? null : pattern.matcher(url.trim().toLowerCase(java.util.Locale.ROOT));
        if (matcher == null || !matcher.matches()) {
            throw new InvalidHostException(INVALID_URL_MESSAGE, reported(url), null);
        }
        return "https://" + matcher.group(1) + path;
    }

    private static String reported(String url) {
        if (url == null) {
            return null;
        }
        return url.length() > MAX_REPORTED_LENGTH ? url.substring(0, MAX_REPORTED_LENGTH) : url;
    }
}
