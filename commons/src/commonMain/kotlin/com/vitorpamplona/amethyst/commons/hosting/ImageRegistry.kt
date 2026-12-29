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
package com.vitorpamplona.amethyst.commons.hosting

import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Asks an image's registry whether it has the image, the way `docker pull` would find it, before a
 * machine is rented to run it: a setup that can't download its image leaves a billed machine that
 * serves nothing. Anonymous, over the registry HTTP API (the OCI distribution spec): the manifest
 * request answers 401 with a `Bearer` challenge, the challenge's realm gives a pull token, and the
 * manifest request with it answers 200 or 404.
 */
class ImageRegistry(
    private val http: HostingHttp,
) {
    /** A reference split the way Docker reads it. */
    data class Reference(
        val registry: String,
        val repository: String,
        /** A tag, or a `sha256:…` digest. */
        val reference: String,
    )

    /** What the registry said of an image: there with this digest, not there, or no answer ([exists] null). */
    data class Lookup(
        val exists: Boolean?,
        /** The `sha256:…` the reference names now, from `Docker-Content-Digest`, when it is there. */
        val digest: String? = null,
    )

    /** True when the registry has [image], false when it says it hasn't, null when it couldn't tell. */
    suspend fun exists(image: String): Boolean? = lookup(image).exists

    /**
     * [image] looked up like [exists], with the digest its tag names right now, which `docker pull`
     * would get: a tag can move, so a machine pins the digest instead.
     */
    suspend fun lookup(image: String): Lookup {
        val ref = parse(image) ?: return Lookup(null)
        val url = "https://${ref.registry}/v2/${ref.repository}/manifests/${ref.reference}"
        return try {
            var response = http.request("GET", url, headers = mapOf("Accept" to MANIFESTS))
            if (response.status == 401) {
                val token = token(response.headers["www-authenticate"]) ?: return Lookup(null)
                response = http.request("GET", url, headers = mapOf("Accept" to MANIFESTS, "Authorization" to "Bearer $token"))
            }
            when {
                response.isSuccessful -> Lookup(true, response.headers["docker-content-digest"]?.takeIf { it.startsWith("sha256:") })
                response.status == 404 -> Lookup(false)
                else -> Lookup(null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not ask ${ref.registry} for $image", e)
            Lookup(null)
        }
    }

    /** The pull token a `Bearer realm="…",service="…",scope="…"` challenge hands out. */
    private suspend fun token(challenge: String?): String? {
        val params = bearerParams(challenge ?: return null) ?: return null
        val realm = params["realm"] ?: return null
        val query = listOfNotNull(params["service"]?.let { "service=${encode(it)}" }, params["scope"]?.let { "scope=${encode(it)}" }).joinToString("&")
        val response = http.request("GET", if (query.isEmpty()) realm else "$realm?$query")
        if (!response.isSuccessful) return null
        val json = runCatching { Json.parseToJsonElement(response.body).jsonObject }.getOrNull() ?: return null
        return (json["token"] ?: json["access_token"])?.jsonPrimitive?.content
    }

    companion object {
        private const val TAG = "ImageRegistry"

        private const val MANIFESTS =
            "application/vnd.oci.image.index.v1+json, application/vnd.oci.image.manifest.v1+json, " +
                "application/vnd.docker.distribution.manifest.list.v2+json, application/vnd.docker.distribution.manifest.v2+json"

        private const val DOCKER_HUB = "registry-1.docker.io"

        /**
         * Splits [image] as Docker does: the first part is a registry only when it has a dot, a
         * colon or is `localhost`; otherwise it is Docker Hub, where a bare name is under `library/`.
         */
        fun parse(image: String): Reference? {
            val trimmed = image.trim()
            if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
            val (name, reference) =
                when {
                    '@' in trimmed -> trimmed.substringBefore('@') to trimmed.substringAfter('@')
                    trimmed.substringAfterLast('/').contains(':') -> trimmed.substringBeforeLast(':') to trimmed.substringAfterLast(':')
                    else -> trimmed to "latest"
                }
            if (name.isEmpty() || reference.isEmpty()) return null
            val first = name.substringBefore('/')
            val hasRegistry = '/' in name && (first.contains('.') || first.contains(':') || first == "localhost")
            val registry = if (hasRegistry) first else DOCKER_HUB
            val path = if (hasRegistry) name.substringAfter('/') else name
            val repository = if (registry == DOCKER_HUB && '/' !in path) "library/$path" else path
            return Reference(if (registry == "docker.io") DOCKER_HUB else registry, repository, reference)
        }

        /** The quoted parameters of a `Bearer` challenge, or null when it is another scheme. */
        fun bearerParams(challenge: String): Map<String, String>? {
            val trimmed = challenge.trim()
            if (!trimmed.startsWith("Bearer ", ignoreCase = true)) return null
            return PARAM.findAll(trimmed.substring(7)).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
        }

        private val PARAM = Regex("([A-Za-z]+)=\"([^\"]*)\"")

        private fun encode(value: String): String =
            buildString {
                value.encodeToByteArray().forEach { byte ->
                    val c = byte.toInt().toChar()
                    if ((c.isLetterOrDigit() && c.code < 128) || c in "-._~") {
                        append(c)
                    } else {
                        append('%')
                        append(HEX[(byte.toInt() shr 4) and 0xF])
                        append(HEX[byte.toInt() and 0xF])
                    }
                }
            }

        private const val HEX = "0123456789ABCDEF"
    }
}
