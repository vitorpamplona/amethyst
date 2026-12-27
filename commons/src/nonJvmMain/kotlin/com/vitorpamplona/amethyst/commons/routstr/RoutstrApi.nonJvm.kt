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
package com.vitorpamplona.amethyst.commons.routstr

import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.service.http.answersButHidesFromPages
import com.vitorpamplona.quartz.utils.Log
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// A Routstr key and a Cashu token are money: they travel the way money calls do, as on the JVM.
actual fun IRoleBasedHttpClientBuilder.routstrApi(): RoutstrApi = KtorRoutstrApi(::ktorClientForMoney)

/**
 * [RoutstrApi] over Ktor, request for request the JVM's `OkHttpRoutstrApi`; [clientFor] picks the
 * client for each URL. In a browser it reaches the nodes that answer with CORS headers, which
 * routstr-core sends to any page by default; a node that doesn't is told apart from one that is down
 * ([RoutstrError.NOT_FOR_PAGES]).
 */
class KtorRoutstrApi(
    private val clientFor: (String) -> HttpClient,
) : RoutstrApi {
    private fun root(base: String) = base.trim().trimEnd('/').removeSuffix("/v1")

    private suspend fun <T> call(
        method: HttpMethod,
        url: String,
        // Not named `build`: inside the request block that is Ktor's own HttpRequestBuilder.build().
        configure: HttpRequestBuilder.() -> Unit,
        read: (String) -> T?,
    ): T {
        val (status, body) =
            try {
                val response =
                    clientFor(url).request(url) {
                        this.method = method
                        header(HttpHeaders.Accept, "application/json")
                        timeout { requestTimeoutMillis = TIMEOUT_MS }
                        configure()
                    }
                response.status to response.bodyAsText()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The URL names the node only: no key or token is ever in it.
                Log.w(TAG) { "No answer from $url: ${e::class.simpleName}" }
                // Asked only about what sends no money: a lost answer to a payment stays just that.
                val hidden = method == HttpMethod.Get && answersButHidesFromPages(url)
                throw RoutstrException(RoutstrError(null, RoutstrFailure.UNREACHABLE, code = if (hidden) RoutstrError.NOT_FOR_PAGES else null))
            }
        if (!status.isSuccess()) throw RoutstrException(RoutstrErrors.parse(status.value, body))
        return read(body) ?: throw RoutstrException(RoutstrError(status.value, RoutstrFailure.UNEXPECTED))
    }

    private suspend fun <T> get(
        url: String,
        apiKey: String?,
        read: (String) -> T?,
    ): T = call(HttpMethod.Get, url, { bearer(apiKey) }, read)

    private suspend fun <T> post(
        url: String,
        apiKey: String?,
        read: (String) -> T?,
        body: JsonObjectBuilder.() -> Unit,
    ): T {
        val json = buildJsonObject(body).toString()
        return call(
            HttpMethod.Post,
            url,
            {
                bearer(apiKey)
                contentType(ContentType.Application.Json)
                setBody(json)
            },
            read,
        )
    }

    private fun HttpRequestBuilder.bearer(apiKey: String?) {
        if (!apiKey.isNullOrEmpty()) header(HttpHeaders.Authorization, "Bearer $apiKey")
    }

    override suspend fun info(base: String): RoutstrInfo = get(root(base) + "/v1/info", null, RoutstrJson::info)

    override suspend fun models(
        base: String,
        apiKey: String?,
    ): List<RoutstrModel> = get(root(base) + "/v1/models", apiKey) { body -> RoutstrJson.models(body).takeIf { it.isNotEmpty() || RoutstrJson.parse(body) != null } }

    override suspend fun balance(
        base: String,
        apiKey: String,
    ): RoutstrBalance = get(root(base) + "/v1/balance/info", apiKey, RoutstrJson::balance)

    override suspend fun createInvoice(
        base: String,
        amountSats: Long,
        purpose: RoutstrPurpose,
        apiKey: String?,
    ): RoutstrInvoice =
        // A top-up's key goes in Authorization only: the body's `api_key` is deprecated.
        post(root(base) + "/v2/lightning/invoice", apiKey.takeIf { purpose == RoutstrPurpose.TOPUP }, RoutstrJson::invoice) {
            put("amount_sats", amountSats)
            put("purpose", purpose.wire)
        }

    override suspend fun invoiceStatus(
        base: String,
        invoiceId: String,
    ): RoutstrInvoiceStatus {
        // An id is the node's own, but it lands in a path: refuse anything that would change the path.
        if (invoiceId.isEmpty() || invoiceId.any { !(it.isLetterOrDigit() || it == '-' || it == '_') }) {
            throw RoutstrException(RoutstrError(null, RoutstrFailure.NOT_FOUND))
        }
        return get(root(base) + "/v2/lightning/invoice/$invoiceId/status", null, RoutstrJson::invoiceStatus)
    }

    override suspend fun recover(
        base: String,
        bolt11: String,
    ): RoutstrInvoiceStatus = post(root(base) + "/v2/lightning/recover", null, RoutstrJson::invoiceStatus) { put("bolt11", bolt11) }

    override suspend fun createWithCashu(
        base: String,
        token: String,
    ): RoutstrCashuResult = post(root(base) + "/v1/balance/create", null, RoutstrJson::cashu) { put("initial_balance_token", token) }

    override suspend fun topupWithCashu(
        base: String,
        apiKey: String,
        token: String,
    ): RoutstrCashuResult = post(root(base) + "/v1/balance/topup", apiKey, RoutstrJson::cashu) { put("cashu_token", token) }

    private companion object {
        const val TAG = "RoutstrApi"

        /** Long enough for a node that swaps a Cashu token at its mint before it answers. */
        const val TIMEOUT_MS = 60_000L
    }
}
