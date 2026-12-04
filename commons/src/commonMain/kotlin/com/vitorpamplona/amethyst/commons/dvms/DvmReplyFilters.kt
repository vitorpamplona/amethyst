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
package com.vitorpamplona.amethyst.commons.dvms

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryResponse.DvmContentDiscoveryResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.status.DvmStatusEvent

/*
 * Cache queries for a DVM's replies to one of our requests. Anyone who sees the request can
 * answer it, with a feed or with a payment request, and those answers reach the cache through
 * any subscription that fetches by `e` tag. So the queries name the DVM the request was sent
 * to as the only author: no relay filter can stand in for this check.
 */

/** The latest kind-6300 feed [dvm] sent for [requestId]. */
fun dvmContentDiscoveryResponseFilter(
    dvm: HexKey,
    requestId: HexKey,
) = Filter(
    kinds = listOf(DvmContentDiscoveryResponseEvent.KIND),
    authors = listOf(dvm),
    tags = mapOf("e" to listOf(requestId)),
    limit = 1,
)

/** The latest kind-7000 status (processing, payment-required, error) [dvm] sent for [requestId]. */
fun dvmStatusFilter(
    dvm: HexKey,
    requestId: HexKey,
) = Filter(
    kinds = listOf(DvmStatusEvent.KIND),
    authors = listOf(dvm),
    tags = mapOf("e" to listOf(requestId)),
    limit = 1,
)
