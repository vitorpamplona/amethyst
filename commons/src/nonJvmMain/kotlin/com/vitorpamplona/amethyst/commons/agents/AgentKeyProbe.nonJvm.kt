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
package com.vitorpamplona.amethyst.commons.agents

import com.vitorpamplona.amethyst.commons.frontpage.auth
import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.quartz.nipFAAgentKeys.tags.AgentKeyTag
import com.vitorpamplona.quartz.utils.Log
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException

/** The same check as the JVM's (AgentKeyProbe.jvmAndroid.kt), over the same money route. */
actual suspend fun IRoleBasedHttpClientBuilder.probeAgentKey(key: AgentKeyTag): AgentKeyProbeResult {
    // NIP-FA: never send a key in cleartext to another machine, not even to test it.
    if (!key.isUrlAllowed()) return AgentKeyProbeResult.Unreachable
    val preset = AgentProviderPresets.forUrl(key.url)
    val keyChecked = preset == null || preset.keyCheckPath != null
    val url = key.apiRoot() + (preset?.keyCheckPath ?: "/models")
    return try {
        val response = ktorClientForMoney(url).get(url) { auth(key) }
        val body = response.bodyAsText()
        when {
            response.status.isSuccess() -> AgentKeyProbeResult.Ok(countModels(body), keyChecked)
            isKeyRejection(response.status.value, body) -> AgentKeyProbeResult.Rejected(response.status.value)
            else -> AgentKeyProbeResult.Failed(response.status.value)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("AgentKeyProbe", "No answer from the provider", e)
        AgentKeyProbeResult.Unreachable
    }
}
