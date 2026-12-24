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

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotCiphersuites
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.marmot.appComponents.GroupProfileV1
import com.vitorpamplona.marmot.appComponents.MessageRetentionV1
import com.vitorpamplona.marmot.mip01Groups.MarmotGroupData
import com.vitorpamplona.marmot.mip01Groups.MlsCiphersuite
import com.vitorpamplona.quartz.nip01Core.core.toHexKey

object GroupCreateCommand {
    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val name = args.flag("name", "")!!
        val legacy = args.bool("legacy")
        // Disappearing messages (`marmot.group.message-retention.v1`, 0x8005).
        // Fixed at creation: promoting a component to required later needs its
        // state installed first, which is a second commit this command does not
        // make.
        val disappearing = args.flag("disappearing-secs", "")!!
        val disappearingSecs =
            if (disappearing.isEmpty()) {
                null
            } else {
                disappearing.toULongOrNull()?.takeIf { it > 0uL }
                    ?: return Output.error(
                        "bad_args",
                        "--disappearing-secs must be a positive whole number of seconds",
                    )
            }
        // The group's MLS ciphersuite, fixed for its lifetime; it must be one AMY_MARMOT_CIPHERSUITES
        // turns on. Without --ciphersuite it is the app's choice (MarmotCiphersuites.foundingForNewChat).
        val suiteArg = args.flag("ciphersuite", "")!!
        val requested =
            if (suiteArg.isEmpty()) {
                null
            } else {
                Context.parseCiphersuites(suiteArg)?.singleOrNull()?.let { MlsCiphersuite.fromId(it) }
                    ?: return Output.error("bad_args", "--ciphersuite must be one ciphersuite id, such as 0x0020")
            }
        args.rejectUnknown()
        if (legacy && requested != null && requested != MlsCiphersuite.DEFAULT) return Output.error("bad_args", "a --legacy group runs only 0x0001")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // As the app founds a chat: on the strongest suite this account's linked devices all run
            // when they join it, else (alone, or with disappearing messages) on 0x0001.
            val ciphersuite =
                when {
                    requested != null -> {
                        requested
                    }

                    legacy -> {
                        MlsCiphersuite.DEFAULT
                    }

                    else -> {
                        MarmotCiphersuites.foundingForNewChat(
                            supported = ctx.marmot.supportedCiphersuites,
                            deviceGroupsOn = ctx.marmotDevices != null,
                            devicesLinked =
                                ctx.marmotDevices
                                    ?.state
                                    ?.value
                                    ?.linked == true,
                            retention = disappearingSecs != null,
                        )
                    }
                }
            if (ciphersuite.id !in ctx.marmot.supportedCiphersuites) {
                return Output.error("bad_args", "ciphersuite ${ciphersuite.code} is not turned on: set ${Context.CIPHERSUITES_ENV}")
            }
            val gid = RandomInstance.bytes(32).toHexKey()
            val outboxUrls = ctx.outboxRelays().map { it.url }

            if (legacy) {
                // MIP-era group: its GroupContext requires the `0xF2EE`
                // group-data extension, so only members whose leaves advertise
                // that capability can be added. Kept for reproducing the
                // behaviour of groups already on disk.
                //
                // Bake MarmotGroupData into the epoch-0 GroupContext directly
                // so later invitees receive a pre-populated group from the
                // welcome and never have to chase an undecryptable bootstrap
                // commit that predates their membership.
                // The legacy blob only carries `disappearing_message_secs`
                // from v3 on, so asking for it bumps the version — v1/v2 stays
                // byte-for-byte what MDK's older parser accepts.
                val metadata =
                    MarmotGroupData
                        .bootstrap(
                            nostrGroupId = gid,
                            creatorPubKey = ctx.identity.pubKeyHex,
                            outboxRelays = outboxUrls,
                            name = name,
                        ).let {
                            if (disappearingSecs == null) {
                                it
                            } else {
                                it.copy(disappearingMessageSecs = disappearingSecs, version = 3)
                            }
                        }
                ctx.marmot.createGroup(gid, initialMetadata = metadata)
            } else {
                // Current profile by default. The difference is what the group
                // REQUIRES of a joining leaf: a current-profile group asks for
                // the account identity proof, which every conformant peer's
                // KeyPackage carries, while a legacy group asks for `0xF2EE`,
                // which none of them do. Defaulting to legacy made every
                // outside member un-addable.
                val devices = ctx.marmotDevices
                if (devices != null && disappearingSecs == null) {
                    // Device groups on: the chat starts with this account's linked devices in it.
                    devices.createChat(gid, outboxUrls, if (name.isEmpty()) null else GroupProfileV1(name, ""), ciphersuite = ciphersuite)
                } else {
                    ctx.marmot.createCurrentProfileGroup(
                        nostrGroupId = gid,
                        relays = outboxUrls,
                        profile = if (name.isEmpty()) null else GroupProfileV1(name, ""),
                        retention = disappearingSecs?.let { MessageRetentionV1(it) },
                        ciphersuite = ciphersuite,
                    )
                }
            }

            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "mls_group_id" to ctx.marmot.mlsGroupIdHex(gid),
                    "name" to name,
                    "profile" to if (legacy) "legacy" else "current",
                    "ciphersuite" to
                        ctx.marmot.groupManager
                            .getGroup(gid)
                            ?.let {
                                "0x" +
                                    it.cipherSuite.id
                                        .toString(16)
                                        .padStart(4, '0')
                            },
                    "epoch" to ctx.marmot.groupEpoch(gid),
                ),
            )
            return 0
        }
    }
}
