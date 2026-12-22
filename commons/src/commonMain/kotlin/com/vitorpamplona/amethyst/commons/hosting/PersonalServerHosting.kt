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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Creating and watching one account's personal server, step by step, so every screen of it is a
 * [Step]. Each step can be resumed: the [Deployment] is saved the moment the host returns a
 * machine, so a phone that dies halfway finds the machine (and its bill) again on the next start.
 */
class PersonalServerHosting(
    private val owner: HexKey,
    private val providers: List<HostingProvider>,
    private val secrets: HostingSecrets,
    private val http: HostingHttp,
    private val settings: () -> PersonalServerSettings,
    private val fetchStatus: suspend (PersonalServerAddresses) -> Result<PersonalServerStatus>,
    private val recipe: ServerRecipe = ServerRecipes.GEODE_PERSONAL,
    private val pollMs: Long = 10_000,
    private val serverTimeoutMs: Long = 20 * 60_000,
) {
    sealed interface Step {
        data object Loading : Step

        /** No server yet: pick a host. */
        data class PickProvider(
            val providers: List<HostingProvider>,
        ) : Step

        /** Create an account if needed, then paste a token. */
        data class SignIn(
            val provider: HostingProvider,
            val checking: Boolean = false,
            val error: String? = null,
        ) : Step

        data class PickPlan(
            val provider: HostingProvider,
            val account: HostingAccount,
            val plans: List<HostingPlan>,
            val error: String? = null,
        ) : Step

        /** Waiting on the host for the machine, then on the machine for the server. */
        data class Creating(
            val deployment: Deployment,
            val phase: Phase,
        ) : Step

        data class Running(
            val deployment: Deployment,
            val status: PersonalServerStatus?,
            val error: String? = null,
        ) : Step

        /** Something stopped the setup; [deployment] is set when a machine exists (and is billed). */
        data class Failed(
            val message: String,
            val deployment: Deployment?,
        ) : Step
    }

    enum class Phase { MACHINE, SERVER }

    private val _step = MutableStateFlow<Step>(Step.Loading)
    val step: StateFlow<Step> = _step.asStateFlow()

    /** The adapter a saved deployment was made with. */
    fun provider(id: String): HostingProvider? = providers.firstOrNull { it.id == id }

    /** Where to start: the saved server if there is one, else the host list. */
    suspend fun load() {
        val saved = secrets.deployment(owner)
        if (saved == null) {
            _step.value = Step.PickProvider(providers)
            return
        }
        resume(saved)
    }

    fun pickProvider(provider: HostingProvider) {
        _step.value = Step.SignIn(provider)
    }

    fun back() {
        _step.value = Step.PickProvider(providers)
    }

    /** Checks the token with the host and, when it works, keeps it and lists the plans. */
    suspend fun signIn(
        provider: HostingProvider,
        token: String,
    ) {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return
        _step.value = Step.SignIn(provider, checking = true)
        try {
            val account = provider.account(trimmed)
            secrets.saveToken(provider.id, owner, trimmed)
            val plans = provider.plans(trimmed, recipe.minMemoryMb)
            _step.value = Step.PickPlan(provider, account, plans)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Sign-in at ${provider.id} failed", e)
            _step.value = Step.SignIn(provider, error = e.message ?: e::class.simpleName)
        }
    }

    /** Rents the machine and follows it until the server answers. */
    suspend fun create(
        provider: HostingProvider,
        plan: HostingPlan,
        region: HostingRegion,
    ) {
        val token = secrets.token(provider.id, owner) ?: return run { _step.value = Step.SignIn(provider) }
        val machine =
            try {
                val userData = SetupScript.render(recipe, settings())
                provider.create(token, MachineRequest(name = "amethyst-${owner.take(8)}", planId = plan.id, regionId = region.id, userData = userData))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Create at ${provider.id} failed", e)
                val current = _step.value
                _step.value = if (current is Step.PickPlan) current.copy(error = e.message) else Step.Failed(e.message ?: "", null)
                return
            }
        val deployment =
            Deployment(
                providerId = provider.id,
                machineId = machine.id,
                planId = plan.id,
                regionId = region.id,
                recipeId = recipe.id,
                recipeVersion = recipe.version,
                monthlyPriceCents = plan.monthlyPriceCents,
                currency = plan.currency,
                createdAt = TimeUtils.now(),
                host = machine.ipv4,
            )
        secrets.saveDeployment(owner, deployment)
        resume(deployment)
    }

    /** Picks up a saved [deployment] wherever it stopped. */
    suspend fun resume(deployment: Deployment) {
        val provider = provider(deployment.providerId) ?: return fail("Unknown host ${deployment.providerId}", deployment)
        val token = secrets.token(provider.id, owner) ?: return run { _step.value = Step.SignIn(provider) }
        try {
            var current = deployment
            _step.value = Step.Creating(current, Phase.MACHINE)
            while (current.host == null) {
                val machine = provider.machine(token, current.machineId) ?: return gone(current)
                if (machine.ipv4 != null && machine.status == Machine.Status.RUNNING) {
                    current = current.copy(host = machine.ipv4)
                    secrets.saveDeployment(owner, current)
                } else {
                    delay(pollMs)
                }
            }
            _step.value = Step.Creating(current, Phase.SERVER)
            val started = TimeUtils.nowMillis()
            while (!answers(current)) {
                if (TimeUtils.nowMillis() - started > serverTimeoutMs) return fail("The server did not answer at ${current.host}", current)
                delay(pollMs)
            }
            _step.value = Step.Running(current, null)
            refreshStatus()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Following ${deployment.machineId} failed", e)
            fail(e.message ?: e::class.simpleName.orEmpty(), deployment)
        }
    }

    /** The relay's NIP-11 over HTTPS: the certificate is issued and geode is up. */
    private suspend fun answers(deployment: Deployment): Boolean {
        val addresses = deployment.addresses ?: return false
        return try {
            http.request("GET", addresses.blossom, headers = mapOf("Accept" to "application/nostr+json")).isSuccessful
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG) { "Not answering yet at ${addresses.blossom}: ${e.message}" }
            false
        }
    }

    suspend fun refreshStatus() {
        val running = _step.value as? Step.Running ?: return
        val addresses = running.deployment.addresses ?: return
        _step.value =
            fetchStatus(addresses).fold(
                onSuccess = { running.copy(status = it, error = null) },
                onFailure = { running.copy(error = it.message) },
            )
    }

    /** Destroys the machine, which stops its bill, and forgets it. */
    suspend fun destroy() {
        val deployment =
            when (val s = _step.value) {
                is Step.Running -> s.deployment
                is Step.Failed -> s.deployment
                is Step.Creating -> s.deployment
                else -> null
            } ?: return
        val provider = provider(deployment.providerId) ?: return
        val token = secrets.token(provider.id, owner) ?: return run { _step.value = Step.SignIn(provider) }
        try {
            provider.destroy(token, deployment.machineId)
            secrets.deleteDeployment(owner)
            _step.value = Step.PickProvider(providers)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Destroying ${deployment.machineId} failed", e)
            fail(e.message ?: "", deployment)
        }
    }

    private suspend fun gone(deployment: Deployment) {
        // Destroyed on the host's own site: nothing is billed any more.
        secrets.deleteDeployment(owner)
        _step.value = Step.Failed("The machine is gone from ${deployment.providerId}", null)
    }

    private fun fail(
        message: String,
        deployment: Deployment?,
    ) {
        _step.value = Step.Failed(message, deployment)
    }

    companion object {
        private const val TAG = "PersonalServerHosting"
    }
}
