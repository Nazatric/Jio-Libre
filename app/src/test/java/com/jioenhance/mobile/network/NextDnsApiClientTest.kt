package com.jioenhance.mobile.network

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Verifies the NextDNS REST client: credential handling, the rewrite lifecycle and the refusal to
 * touch carrier production domains.
 */
class NextDnsApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: NextDnsApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = NextDnsApiClient(baseUrl = server.url("/").toString().trimEnd('/'))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `profile validation rejects malformed identifiers`() {
        assertNotNull(NextDnsApiClient.validateProfileId(""))
        assertNotNull(NextDnsApiClient.validateProfileId("ab"))
        assertNotNull(NextDnsApiClient.validateProfileId("with space"))
        assertNull(NextDnsApiClient.validateProfileId("ab12cd"))
    }

    @Test
    fun `the provisioning host is the only carrier domain that may be rewritten`() {
        // The set-top box provisioning host is the one carrier name this app redirects.
        assertNull(NextDnsApiClient.validateAuthorizedLabHostname("acs.oss.jio.com"))
        assertNull(NextDnsApiClient.validateAuthorizedLabHostname("acs.oss.jio.com."))
        assertTrue(NextDnsApiClient.isAcsRedirectHostname("ACS.OSS.JIO.COM"))
    }

    @Test
    fun `every other carrier production domain is refused`() {
        assertNotNull(NextDnsApiClient.validateAuthorizedLabHostname("something.jio.com"))
        assertNotNull(NextDnsApiClient.validateAuthorizedLabHostname("www.jio.com"))
        assertNotNull(NextDnsApiClient.validateAuthorizedLabHostname("acs.ril.com"))
        assertNotNull(NextDnsApiClient.validateAuthorizedLabHostname("reliancejio.com"))
        assertNotNull(NextDnsApiClient.validateAuthorizedLabHostname(""))
        assertNotNull(NextDnsApiClient.validateAuthorizedLabHostname("not a hostname"))
        assertNull(NextDnsApiClient.validateAuthorizedLabHostname("acs-lab.home.arpa"))
        assertNull(NextDnsApiClient.validateAuthorizedLabHostname("router.lan"))
    }

    @Test
    fun `a valid profile is fetched with the API key header`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"data":{"name":"Lab","setup":{"ipv4":["45.90.28.7","45.90.30.7"]}}}
                """.trimIndent(),
            ),
        )
        val result = client.verifyCredentialsAndFetchProfile("ab12cd", "secret-key")
        assertTrue(result is NextDnsOperationResult.Success)
        val summary = (result as NextDnsOperationResult.Success).value
        assertEquals("Lab", summary.name)
        assertEquals("45.90.28.7", summary.dnsIpv4Primary)
        assertEquals("45.90.30.7", summary.dnsIpv4Secondary)
        assertEquals("ab12cd.dns.nextdns.io", summary.dotHostname)

        val request: RecordedRequest = server.takeRequest()
        assertEquals("/profiles/ab12cd", request.path)
        assertEquals("secret-key", request.getHeader("X-Api-Key"))
    }

    @Test
    fun `a missing API key fails before any request is made`() = runBlocking {
        val result = client.verifyCredentialsAndFetchProfile("ab12cd", "")
        assertTrue(result is NextDnsOperationResult.Failure)
        assertEquals("missing_api_key", (result as NextDnsOperationResult.Failure).errorCode)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `an unauthorised response is mapped to a readable message`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"errors":[{"code":"unauthorized"}]}"""))
        val result = client.verifyCredentialsAndFetchProfile("ab12cd", "bad-key")
        assertTrue(result is NextDnsOperationResult.Failure)
        val failure = result as NextDnsOperationResult.Failure
        assertEquals(401, failure.httpStatus)
        assertTrue(failure.userMessage.contains("Authentication rejected"))
    }

    @Test
    fun `rewrites are listed and parsed`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"data":[
                  {"id":"abc","name":"acs-lab.home.arpa","type":"A","content":"192.168.29.180"},
                  {"id":"def","name":"other.home.arpa","type":"A","content":"192.168.29.181"}
                ]}
                """.trimIndent(),
            ),
        )
        val result = client.listRewrites("ab12cd", "secret-key")
        assertTrue(result is NextDnsOperationResult.Success)
        val rewrites = (result as NextDnsOperationResult.Success).value
        assertEquals(2, rewrites.size)
        assertEquals("abc", rewrites[0].id)
        assertEquals("192.168.29.180", rewrites[0].content)
    }

    @Test
    fun `a rewrite is created and verified`() = runBlocking {
        // 1. list (no existing rewrite)  2. create
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[]}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":{"id":"newid","name":"acs-lab.home.arpa","content":"192.168.29.180"}}""",
            ),
        )
        val result = client.upsertLabRewrite("ab12cd", "secret-key", "acs-lab.home.arpa", "192.168.29.180")
        assertTrue(result is NextDnsOperationResult.Success)
        assertEquals("newid", (result as NextDnsOperationResult.Success).value.id)

        val list = server.takeRequest()
        assertEquals("/profiles/ab12cd/rewrites", list.path)
        assertEquals("GET", list.method)

        val create = server.takeRequest()
        assertEquals("/profiles/ab12cd/rewrites", create.path)
        assertEquals("POST", create.method)
        val body = create.body.readUtf8()
        assertTrue(body.contains("acs-lab.home.arpa"))
        assertTrue(body.contains("192.168.29.180"))
    }

    @Test
    fun `an existing rewrite is deleted before the new one is created`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":[{"id":"old","name":"acs-lab.home.arpa","type":"A","content":"192.168.29.10"}]}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":{}}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":{"id":"new","name":"acs-lab.home.arpa","content":"192.168.29.180"}}""",
            ),
        )
        val result = client.upsertLabRewrite("ab12cd", "secret-key", "acs-lab.home.arpa", "192.168.29.180")
        assertTrue(result is NextDnsOperationResult.Success)
        assertEquals("new", (result as NextDnsOperationResult.Success).value.id)

        val list = server.takeRequest()
        assertEquals("GET", list.method)

        val delete = server.takeRequest()
        assertEquals("/profiles/ab12cd/rewrites/old", delete.path)
        assertEquals("DELETE", delete.method)
    }

    @Test
    fun `another carrier hostname is refused before any request is made`() = runBlocking {
        val result = client.upsertLabRewrite("ab12cd", "secret-key", "something.jio.com", "192.168.29.180")
        assertTrue(result is NextDnsOperationResult.Failure)
        assertEquals("unauthorized_hostname", (result as NextDnsOperationResult.Failure).errorCode)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `the provisioning host is rewritten for the phone address`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[]}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":{"id":"acsid","name":"acs.oss.jio.com","content":"192.168.29.180"}}""",
            ),
        )
        val result = client.upsertRewrite(
            profileId = "ab12cd",
            apiKey = "secret-key",
            hostname = "acs.oss.jio.com",
            targetLanIpv4 = "192.168.29.180",
        )
        assertTrue("Unexpected result: $result", result is NextDnsOperationResult.Success)
        assertEquals("acsid", (result as NextDnsOperationResult.Success).value.id)
    }

    @Test
    fun `a public target address is refused`() = runBlocking {
        val result = client.upsertLabRewrite("ab12cd", "secret-key", "acs-lab.home.arpa", "8.8.8.8")
        assertTrue(result is NextDnsOperationResult.Failure)
        assertEquals("invalid_target_ip", (result as NextDnsOperationResult.Failure).errorCode)
    }

    @Test
    fun `the linked IP URL must be https`() = runBlocking {
        val result = client.refreshLinkedIp("http://link-ip.nextdns.io/abc")
        assertTrue(result is NextDnsOperationResult.Failure)
        assertEquals("insecure_url", (result as NextDnsOperationResult.Failure).errorCode)
    }

    @Test
    fun `the linked IP refresh reports the server answer`() = runBlocking {
        val heldCertificate = HeldCertificate.Builder()
            .addSubjectAlternativeName("localhost")
            .addSubjectAlternativeName("127.0.0.1")
            .build()
        val certificates = HandshakeCertificates.Builder()
            .heldCertificate(heldCertificate)
            // The held certificate is not trusted automatically, it has to be added explicitly.
            .addTrustedCertificate(heldCertificate.certificate)
            .build()
        // The TLS mock server has to be created and configured before it is started.
        val tlsServer = MockWebServer()
        tlsServer.useHttps(certificates.sslSocketFactory(), false)
        tlsServer.start()
        try {
            tlsServer.enqueue(MockResponse().setResponseCode(200).setBody("OK"))

            val httpsClient = NextDnsApiClient(
                baseUrl = tlsServer.url("/").toString().trimEnd('/'),
                httpClient = OkHttpClient.Builder()
                    .sslSocketFactory(certificates.sslSocketFactory(), certificates.trustManager)
                    .build(),
            )
            val result = httpsClient.refreshLinkedIp(tlsServer.url("/link").toString())
            assertTrue("Unexpected result: $result", result is NextDnsOperationResult.Success)
            assertEquals("OK", (result as NextDnsOperationResult.Success).value)
        } finally {
            tlsServer.shutdown()
        }
    }

    @Test
    fun `the API key is never part of the error message`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        val result = client.verifyCredentialsAndFetchProfile("ab12cd", "super-secret-key")
        assertTrue(result is NextDnsOperationResult.Failure)
        val failure = result as NextDnsOperationResult.Failure
        assertFalse(failure.userMessage.contains("super-secret-key"))
        assertNull(failure.userMessage.takeIf { it.contains("super-secret-key") })
    }
}
