/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.GlobalArgs
import com.vitorpamplona.amethyst.cli.Output
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class CurlArgsTest {
    private val url = "https://example.com/api"

    private fun parse(vararg args: String) = CurlArgs.parse(args.toList()) { path -> if (path == "body.json") "{}\n".encodeToByteArray() else throw BadArgs("no $path") }

    private fun assertRequest(
        method: String,
        signed: String,
        vararg args: String,
    ) {
        val curl = parse(*args)
        assertEquals("$method $signed", "${curl.method} ${curl.url}", args.toList().toString())
    }

    private fun refused(vararg args: String) {
        assertFailsWith<BadArgs>("${args.toList()} should be refused") { parse(*args) }
    }

    /** nak's own TestParseCurlArgs, case for case. */
    @Test
    fun naksCases() {
        assertRequest("GET", "https://example.com/api", "https://example.com/api")
        assertRequest("PUT", "https://example.com/upload", "--upload-file", "test.bin", "https://example.com/upload")
        assertRequest("PUT", "https://example.com/upload", "-T", "test.bin", "https://example.com/upload")
        assertRequest("POST", "https://example.com/api", "-XPOST", "https://example.com/api")
        assertRequest("DELETE", "https://example.com/item", "--request=delete", "https://example.com/item")
        assertRequest("PATCH", "https://example.com/upload", "--upload-file", "test.bin", "-X", "PATCH", "https://example.com/upload")
        assertRequest("POST", "https://example.com/post", "-d", "hello", "https://example.com/post")
    }

    @Test
    fun theMethodCurlWillUse() {
        assertRequest("POST", url, "--json", "{}", url)
        assertRequest("HEAD", url, "-I", url)
        assertRequest("HEAD", url, "-sI", "--url", url)
        assertRequest("POST", url, "-F", "a=b", url)
        assertRequest("GET", "$url?a=1&b=2", "-G", "-d", "a=1", "--data-raw", "b=2", url)
        assertRequest("GET", "$url?x=0&a=1", "-Gda=1", "$url?x=0#frag")
        assertRequest("DELETE", url, "-sSXDELETE", url)
        // A value is a value, whatever it looks like.
        assertRequest("GET", url, "-o", "https://not-the-url.example/", "-A", "-X", url)
        assertRequest("GET", url, "--no-buffer", "--no-location", "--", url)
    }

    @Test
    fun curlGetsWhatWasSignedFor() {
        assertEquals(listOf("--silent", "--request", "DELETE", "--output", "f", "--url", url), parse("-sXdelete", "-of", url).argv)
        assertEquals(listOf("--data", "a=b", "--url", url), parse("--data=a=b", url).argv)
    }

    @Test
    fun theBodyIsKnownOnlyWhenOneOptionSendsItAsItIs() {
        fun body(vararg args: String) = parse(*args, url).body?.decodeToString()
        assertEquals("hi", body("-d", "hi"))
        assertEquals("@hi", body("--data-raw", "@hi"))
        assertEquals("{}\n", body("--json", "@body.json"))
        assertEquals("{}\n", body("--data-binary", "@body.json"))
        assertNull(body("-d", "@body.json"), "--data drops line breaks")
        assertNull(body("--data-binary", "@-"))
        assertNull(body("-d", "a", "-d", "b"))
        assertNull(body("--data-urlencode", "a=b c"))
        assertNull(body("-F", "a=b"))
        assertNull(body("-G", "-d", "a=b"))
        refused("--json", "@missing", url)
    }

    @Test
    fun nothingThatSendsTheSignatureElsewherePasses() {
        refused()
        refused("example.com")
        refused("ftp://example.com/x")
        refused(url, url)
        refused(url, "--url", "https://evil.example/")
        refused(url, "--next", url)
        refused("-:", url)
        refused("-K", "f", url)
        refused("--config=f", url)
        refused("-L", "--location-trusted", url)
        refused("--variable", "x=y", "--expand-url", "{{x}}", url)
        refused("--url-query", "a=b", url)
        refused("--request-target", "/x", url)
        refused("https://example.com/{a,b}")
        refused("https://example.com/[1-9]")
        assertRequest("GET", "https://example.com/[1]", "-g", "https://example.com/[1]")
        assertRequest("GET", "http://[::1]:80/x", "http://[::1]:80/x")
        refused("https://user:pass@example.com/")
        refused("-u", "a:b", url)
        refused("-n", url)
        refused("-H", "authorization: Bearer x", url)
        refused("-H", "Authorization;", url)
        refused("-H", "@-", url)
        refused("--no-such-option", url)
        refused("-sÿ", url)
        refused("-X")
        refused("-X", "GET /x HTTP/1.1\r\nHost: evil", url)
    }

    @Test
    fun aUrlCurlWouldChangeIsRefused() {
        refused("https://example.com/a/../b")
        refused("-T", "f", "https://example.com/dir/")
        refused("-T", "f", "https://example.com")
        refused("-G", "--data-urlencode", "a=b c", url)
        refused("-G", "-d", "a=b c", url)
        refused("-G", "-d", "@body.json", url)
    }

    @Test
    fun everythingAfterCurlIsCurls() {
        val globals = GlobalArgs.parse(arrayOf("--account", "bob", "curl", "--json", "{}", "-v", "--account", "x", "--help", url))
        assertEquals("bob", globals.account)
        assertEquals(Output.Mode.TEXT, globals.mode)
        assertEquals(false, globals.verbose || globals.help)
        assertEquals(listOf("curl", "--json", "{}", "-v", "--account", "x", "--help", url), globals.command)
        // Only as the command: elsewhere it is a word like any other.
        assertEquals(Output.Mode.JSON, GlobalArgs.parse(arrayOf("search", "curl", "--json")).mode)
    }
}
