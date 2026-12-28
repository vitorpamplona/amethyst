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
import java.io.File
import java.io.IOException

/**
 * A curl command line, read far enough to know the one request it makes: what NIP-98 has to sign.
 *
 * curl's options are listed here with whether they take a value, because without that `-o URL` and
 * `-X URL` can't be told apart; an option that is not listed is refused rather than guessed. So is
 * whatever would send the signed header to something other than the signed request: several URLs, a
 * config file, `--location-trusted`, URL patterns, another login.
 */
internal class CurlArgs private constructor(
    /** The arguments for curl: what was typed, with short options taken apart and `--name=value` split. */
    val argv: List<String>,
    /** The URL the server will see. */
    val url: String,
    val method: String,
    /** The body, when it is one piece that is known before curl runs. */
    val body: ByteArray?,
    /** Every option used, by its long name. */
    val options: Set<String>,
) {
    /** One piece of request data: its option and value. */
    private class Data(
        val option: String,
        val value: String,
    )

    private class Parser(
        private val given: List<String>,
        private val readFile: (String) -> ByteArray,
    ) {
        private val argv = mutableListOf<String>()
        private val options = linkedSetOf<String>()
        private val urls = mutableListOf<String>()
        private val data = mutableListOf<Data>()
        private var requested: String? = null
        private var form = false
        private var upload = false
        private var i = 0

        fun parse(): CurlArgs {
            while (i < given.size) {
                val token = given[i++]
                when {
                    token == "--" -> {
                        given.subList(i, given.size).forEach(::url)
                        i = given.size
                    }

                    token.startsWith("--") -> {
                        long(token)
                    }

                    token.length > 1 && token.startsWith("-") -> {
                        shorts(token)
                    }

                    else -> {
                        url(token)
                    }
                }
            }
            return finish()
        }

        private fun long(token: String) {
            val name = token.substring(2).substringBefore('=')
            val inline = if ('=' in token) token.substringAfter('=') else null
            REFUSED[name]?.let { throw BadArgs("curl's --$name can't be signed for: $it") }
            if (name.startsWith("expand-")) throw BadArgs("curl's --$name can't be signed for: amy does not see what it expands to")
            when {
                name in VALUES -> {
                    option(name, inline ?: next("--$name"))
                }

                name in SWITCHES || name.removePrefix("no-") in NEGATABLE || (name.startsWith("no-") && name.substring(3) in SWITCHES) -> {
                    if (inline != null) throw BadArgs("curl's --$name takes no value")
                    options += name
                    argv += "--$name"
                }

                else -> {
                    throw BadArgs("unknown curl option --$name")
                }
            }
        }

        private fun shorts(token: String) {
            var at = 1
            while (at < token.length) {
                val name = SHORTS[token[at]] ?: throw BadArgs("unknown curl option -${token[at]}")
                at++
                REFUSED[name]?.let { throw BadArgs("curl's -${token[at - 1]} (--$name) can't be signed for: $it") }
                if (name in VALUES) {
                    option(name, if (at < token.length) token.substring(at) else next("-${token[at - 1]}"))
                    return
                }
                options += name
                argv += "--$name"
            }
        }

        private fun next(spelling: String): String = if (i < given.size) given[i++] else throw BadArgs("curl's $spelling needs a value")

        private fun option(
            name: String,
            typed: String,
        ) {
            var value = typed
            when (name) {
                "url" -> return url(value)
                "request" -> value = method(value)
                "header" -> checkHeader(value)
                "form", "form-string" -> form = true
                "upload-file" -> upload = true
                in DATA -> data += Data(name, value)
            }
            options += name
            argv += "--$name"
            argv += value
        }

        private fun method(value: String): String {
            val method = value.trim('"').uppercase()
            if (method.isEmpty() || !method.all { it in 'A'..'Z' || it == '-' }) throw BadArgs("'${value.take(40)}' is not an HTTP method")
            requested = method
            return method
        }

        private fun checkHeader(value: String) {
            val lines =
                if (value.startsWith("@")) {
                    if (value == "@-") throw BadArgs("headers from stdin can't be signed for: amy can't check them")
                    readFile(value.substring(1)).decodeToString().lines()
                } else {
                    listOf(value)
                }
            if (lines.any {
                    it
                        .trim()
                        .substringBefore(':')
                        .substringBefore(';')
                        .trim()
                        .equals("authorization", ignoreCase = true)
                }
            ) {
                throw BadArgs("the Authorization header is the one amy signs: leave yours out")
            }
        }

        private fun url(value: String) {
            if (!HTTP.containsMatchIn(value)) throw BadArgs("'${value.take(80)}' is not an http(s) URL; write it with its https://")
            urls += value
        }

        private fun finish(): CurlArgs {
            if (urls.isEmpty()) throw BadArgs("no URL: amy curl [curl options] URL")
            if (urls.size > 1) throw BadArgs("one URL at a time: the signature is for a single request")
            val typed = urls.single()
            val rest = typed.substringAfter("://")
            val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
            val target = rest.substring(authority.length)
            if (authority.isEmpty()) throw BadArgs("the URL has no host")
            if ('@' in authority) throw BadArgs("a URL with a user or password logs in on its own, and can't be signed for")
            if ("globoff" !in options && target.any { it in "{}[]" }) throw BadArgs("{} and [] in a URL are patterns to curl: add -g to send them as they are")
            if (DOT_SEGMENT.containsMatchIn(target.substringBefore('?').substringBefore('#'))) throw BadArgs("curl rewrites a path with '.' or '..' in it: write the final one")
            if (upload && !target.substringBefore('?').substringBefore('#').let { it.isNotEmpty() && !it.endsWith("/") }) {
                throw BadArgs("curl adds the file's name to an upload URL that ends in '/': write the whole URL")
            }

            val get = "get" in options
            val method =
                requested ?: when {
                    upload -> "PUT"
                    "head" in options -> "HEAD"
                    get -> "GET"
                    data.isNotEmpty() || form -> "POST"
                    else -> "GET"
                }
            val url = typed.substringBefore('#')
            argv += "--url"
            argv += typed
            return CurlArgs(argv, if (get && data.isNotEmpty()) withQuery(url) else url, method, if (get) null else body(), options)
        }

        /** What `-G` makes of the data: curl adds it to the URL as it is, so it must already be URL text. */
        private fun withQuery(url: String): String {
            data.forEach {
                val literal = it.option == "data-raw" || !it.value.startsWith("@")
                if (it.option == "data-urlencode" || !literal || !QUERY.matches(it.value)) {
                    throw BadArgs("with -G amy can only sign data that is already URL-encoded text: put it in the URL")
                }
            }
            return url + (if ('?' in url) "&" else "?") + data.joinToString("&") { it.value }
        }

        /** The bytes curl will send, when they come from one option that sends them unchanged. */
        private fun body(): ByteArray? {
            val only = data.singleOrNull()?.takeIf { !form && !upload } ?: return null
            val fromFile = only.option != "data-raw" && only.value.startsWith("@")
            return when {
                only.option == "data-urlencode" -> null

                !fromFile -> only.value.encodeToByteArray()

                // --data drops a file's line breaks; stdin is curl's to read.
                only.option == "data" || only.option == "data-ascii" || only.value == "@-" -> null

                else -> readFile(only.value.substring(1))
            }
        }
    }

    companion object {
        fun parse(
            args: List<String>,
            readFile: (String) -> ByteArray = ::fileBytes,
        ): CurlArgs = Parser(args, readFile).parse()

        private fun fileBytes(path: String): ByteArray =
            try {
                File(path).readBytes()
            } catch (e: IOException) {
                throw BadArgs("could not read $path")
            }

        private val HTTP = Regex("^https?://", RegexOption.IGNORE_CASE)
        private val DOT_SEGMENT = Regex("(^|/)\\.{1,2}(/|$)")
        private val QUERY = Regex("[A-Za-z0-9\\-._~!$'()*+,;=:@/?%&]*")
        private val DATA = setOf("data", "data-ascii", "data-binary", "data-raw", "data-urlencode", "json")

        private fun words(text: String) = text.split(Regex("\\s+")).filterTo(HashSet()) { it.isNotEmpty() }

        /** Options no signed request can have, and why. */
        private val REFUSED: Map<String, String> =
            buildMap {
                put("config", "a config file can name other requests")
                put("next", "it starts another request")
                put("location-trusted", "it sends the signature on to other hosts")
                put("url-query", "write the query in the URL")
                put("request-target", "it asks for something other than the URL")
                put("variable", "amy does not see what it expands to")
                put("proto-default", "write the URL's scheme")
                listOf("user", "oauth2-bearer", "digest", "ntlm", "ntlm-wb", "negotiate", "anyauth", "aws-sigv4", "netrc", "netrc-file", "netrc-optional")
                    .forEach { put(it, "it is another login, and the Authorization header is the one amy signs") }
                listOf("help", "manual", "version").forEach { put(it, "it makes no request; run curl itself") }
            }

        private val VALUES =
            words(
                """
                abstract-unix-socket alt-svc cacert capath cert cert-type ciphers connect-timeout connect-to continue-at cookie cookie-jar create-file-mode
                crlfile curves data data-ascii data-binary data-raw data-urlencode dns-interface dns-ipv4-addr dns-ipv6-addr dns-servers doh-url dump-header
                egd-file engine etag-compare etag-save expect100-timeout form form-string happy-eyeballs-timeout-ms header hsts interface json keepalive-time
                key key-type libcurl limit-rate local-port max-filesize max-redirs max-time noproxy output output-dir parallel-max pass pinnedpubkey preproxy
                proto proto-redir proxy proxy-cacert proxy-capath proxy-cert proxy-cert-type proxy-ciphers proxy-crlfile proxy-header proxy-key proxy-key-type
                proxy-pass proxy-pinnedpubkey proxy-service-name proxy-tls13-ciphers proxy-tlsauthtype proxy-tlspassword proxy-tlsuser proxy-user proxy1.0
                random-file range rate referer request resolve retry retry-delay retry-max-time service-name socks4 socks4a socks5 socks5-gssapi-service
                socks5-hostname speed-limit speed-time stderr time-cond tls-max tls13-ciphers tlsauthtype tlspassword tlsuser trace trace-ascii trace-config
                unix-socket upload-file url user-agent write-out
                """,
            )

        private val SWITCHES =
            words(
                """
                basic ca-native cert-status compressed create-dirs crlf disable disallow-username-in-url doh-cert-status doh-insecure fail fail-early
                fail-with-body false-start form-escape get globoff head http0.9 http1.0 http1.1 http2 http2-prior-knowledge http3 http3-only
                ignore-content-length include insecure ipv4 ipv6 junk-session-cookies location parallel parallel-immediate path-as-is post301 post302 post303
                progress-bar proxy-anyauth proxy-basic proxy-ca-native proxy-digest proxy-http2 proxy-insecure proxy-negotiate proxy-ntlm
                proxy-ssl-allow-beast proxy-ssl-auto-client-cert proxy-tlsv1 proxytunnel raw remote-header-name remote-name remote-name-all remote-time
                remove-on-error retry-all-errors retry-connrefused show-error silent socks5-basic socks5-gssapi socks5-gssapi-nec ssl ssl-allow-beast
                ssl-auto-client-cert ssl-no-revoke ssl-reqd ssl-revoke-best-effort sslv2 sslv3 styled-output suppress-connect-headers tcp-fastopen tcp-nodelay
                tlsv1 tlsv1.0 tlsv1.1 tlsv1.2 tlsv1.3 tr-encoding trace-ids trace-time use-ascii verbose xattr
                """,
            )

        /** On by default, so curl documents only their `--no-` form. */
        private val NEGATABLE = words("alpn buffer clobber keepalive npn progress-meter sessionid")

        private val SHORTS: Map<Char, String> =
            words(
                """
                E=cert K=config C=continue-at b=cookie c=cookie-jar d=data q=disable D=dump-header f=fail F=form G=get g=globoff I=head H=header h=help
                0=http1.0 i=include k=insecure 4=ipv4 6=ipv6 j=junk-session-cookies L=location M=manual m=max-time n=netrc :=next N=no-buffer o=output
                Z=parallel #=progress-bar x=proxy U=proxy-user p=proxytunnel r=range e=referer J=remote-header-name O=remote-name R=remote-time X=request
                S=show-error s=silent Y=speed-limit y=speed-time 2=sslv2 3=sslv3 z=time-cond 1=tlsv1 T=upload-file B=use-ascii u=user A=user-agent v=verbose
                V=version w=write-out
                """,
            ).associate { it[0] to it.substring(2) }

        /** What `amy curl` lets through under AMY_LOCAL_ONLY: nothing that can reach another host than the URL's. */
        val LOCAL_ONLY =
            words(
                """
                request data data-ascii data-binary data-raw data-urlencode json form form-string header head get upload-file silent show-error include fail
                fail-with-body output write-out max-time connect-timeout verbose globoff user-agent compressed dump-header no-progress-meter
                """,
            )
    }
}
