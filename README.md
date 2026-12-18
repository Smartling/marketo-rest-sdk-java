# Marketo REST SDK
This module is to provide Java API for Marketo Platform. Only [asset's operations](http://developers.marketo.com/documentation/asset-api/) are planned to be covered by this library.
Currently you can:
 * Emails
   * [List all emails](#listing-all-emails),
   * [Fetch email data by it's ID](#loading-email-info),
   * Load email content,
   * Clone existing email,
   * Update email-content
 * Snippets
   * List snippets
   * Get Snippet by Id
   * Clone Snippet
   * Get Snippet Content by Id
   * Update Snippet Content by Id
 * Folders
   * Browse folders

## Building the codebase

To build the project:

    mvn clean install
    
The same with running integration tests:

    mvn -Pintegration-test clean install -Dmarketo.identity=<...> -Dmarketo.rest=<...> -Dmarketo.clientId=<...> -Dmarketo.clientSecret=<...>

where
  * `marketo.identity` - URL for Marketo Identity Service,
  * `marketo.rest` - URL for Marketo REST endpoint,
  * `marketo.clientId` - [Custom Service](http://developers.marketo.com/documentation/rest/custom-service/) client ID,
  * `marketo.clientSecret`- [Custom Service](http://developers.marketo.com/documentation/rest/custom-service/) client secret.

## Using the client library

### Creating instance of Client

    MarketoClient client = MarketoRestClient.create("https://xxx-xxx-xxx.mktorest.com/identity", "https://xxx-xxx-xxx.mktorest.com/rest")
            .withCredentials("XXXXXXXX-XXXX-XXXX-XXXX-XXXXXXXXXXXX", "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX");

### Connections to internal addresses

Every call, the token call included, goes through one Apache HttpClient with a guarded DNS resolver
(`outbound-http-guard`). A host that resolves to a loopback, private, link-local, CGNAT or other non-public address is
refused with `com.smartling.connectors.outboundhttp.InvalidHostException` before any request is sent; the host is
resolved once per connection and the connection goes to the addresses that were checked. Redirects are not followed.

A test that calls a server on localhost gives the builder an unguarded resolver:

    new MarketoRestClientManagerFactory.Builder().withDnsResolver(SystemDefaultDnsResolver.INSTANCE).build()

### Sharing the factory

A `MarketoRestClientManagerFactory` owns one HTTP client and its connection pool (up to 20 connections per Marketo
host, 200 in all). Build it once, keep it for the life of the application and close it when the application stops;
`create` is cheap and can be called per request. A factory built per call opens a new pool every time and reuses no
connection. A call that finds every connection of its host busy waits for the connection timeout (30 seconds if none is
set) and then fails.

### Behaviour changes for consumers

* Redirects are not followed. A 3xx on a command surfaces as `jakarta.ws.rs.RedirectionException`; on the token call it
  is a `MarketoApiException` whose code is the status.
* The token call turns a reply it cannot read (a gateway page, an empty body) into a `MarketoApiException` with the
  status as its code, and only a 401 with the Marketo error JSON into an `AuthenticationErrorException`.
* The `http(s).proxyHost` system properties are ignored. A proxy resolves the host itself, which would bypass the
  address check. A service that must reach Marketo through a proxy cannot use this client.
* A host that resolves to a non-public address is refused with `InvalidHostException`, and a connection is retired
  after five minutes so that the host is resolved and checked again.

### Checking the URLs a user enters

`MarketoUrls.requireValidIdentityUrl` and `MarketoUrls.requireValidRestUrl` accept only
`https://<id>.mktorest.com/identity` and `https://<id>.mktorest.com/rest` (no user info, port, query or fragment) and
return the canonical form; anything else throws `InvalidHostException` with the fixed message `Invalid Marketo URL`.
They are meant to be called where a URL is saved or a connection is tested, once. `create` does not call them.

### Token cache

Tokens are cached per identity URL, client id and a hash of the client secret, so two tenants that use the same client
id do not share a token.

### Listing all emails

Requesting 20 emails, string from the first one (i.e. with no offset):

    List<Email> page = client.listEmails(0, 20);

Requesting all emails page-by-page. Empty list will be returned when the end is reached:

    List<Email> page;
    int offset = 0;
    do {
        page = client.listEmails(offset, 20);
        offset += 20;
    } while(page.size() > 0);

### Loading email info

    TODO
