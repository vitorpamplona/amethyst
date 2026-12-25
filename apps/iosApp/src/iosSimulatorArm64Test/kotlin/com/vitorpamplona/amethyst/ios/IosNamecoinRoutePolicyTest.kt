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
package com.vitorpamplona.amethyst.ios

import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumXRoute
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumxServer
import kotlin.test.Test
import kotlin.test.assertEquals

class IosNamecoinRoutePolicyTest {
    private val clearnet = ElectrumxServer("electrumx.example.com", 50002)
    private val onion = ElectrumxServer("electrumx-example.onion", 50001, useSsl = false)

    @Test
    fun directRoleUsesDirectClearnetRoute() {
        val policy = policy(useTor = false)

        assertEquals(ElectrumXRoute.Direct, policy.routeFor(clearnet))
    }

    @Test
    fun torRoleUsesCurrentLoopbackPort() {
        val policy = policy(useTor = true, port = 17392)

        assertEquals(ElectrumXRoute.Socks5("127.0.0.1", 17392), policy.routeFor(clearnet))
    }

    @Test
    fun torRoleFailsClosedWhileRouteIsUnavailable() {
        val policy = policy(useTor = true, port = null, bypass = false)

        assertEquals(ElectrumXRoute.Unavailable, policy.routeFor(clearnet))
    }

    @Test
    fun explicitSessionBypassOnlyDirectsClearnet() {
        val policy = policy(useTor = true, port = null, bypass = true)

        assertEquals(ElectrumXRoute.Direct, policy.routeFor(clearnet))
    }

    @Test
    fun customOnionRequiresTorEvenWhenNip05RoleIsDirect() {
        val withoutTor = policy(useTor = false, port = null, bypass = true)
        val withTor = policy(useTor = false, port = 19150, bypass = true)

        assertEquals(ElectrumXRoute.Unavailable, withoutTor.routeFor(onion))
        assertEquals(ElectrumXRoute.Socks5("127.0.0.1", 19150), withTor.routeFor(onion))
        assertEquals(ElectrumXRoute.Unavailable, withoutTor.routeFor(onion.copy(host = onion.host.uppercase() + ".")))
    }

    @Test
    fun invalidTorPortDoesNotBecomeDirectRoute() {
        val policy = policy(useTor = true, port = 0, bypass = false)

        assertEquals(ElectrumXRoute.Unavailable, policy.routeFor(clearnet))
    }

    private fun policy(
        useTor: Boolean,
        port: Int? = null,
        bypass: Boolean = false,
    ) = IosNamecoinRoutePolicy(
        useTor = { useTor },
        socksPort = { port },
        sessionBypass = { bypass },
    )
}
