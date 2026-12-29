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
package com.vitorpamplona.amethyst.commons.model.nipCDSlashCommands

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEventCache
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.SlashCommandEvent
import com.vitorpamplona.quartz.nipCDSlashCommands.installed.InstalledSlashCommandsEvent
import com.vitorpamplona.quartz.nipCDSlashCommands.installed.installedSlashCommandsSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The slash commands (NIP-CD kind 31992, anyone's) the account installed, its kind 10992 list:
 * what the composers complete from and which invocations are drawn as chips.
 */
class InstalledSlashCommandsState(
    val signer: NostrSigner,
    val cache: LocalCache,
    val scope: CoroutineScope,
    val settings: AccountSettings,
) {
    private val privateLists = PrivateTagArrayEventCache<InstalledSlashCommandsEvent>(signer)

    // Creates a long-term reference for this note so that the GC doesn't collect the note itself
    val listNote = cache.getOrCreateAddressableNote(InstalledSlashCommandsEvent.createAddress(signer.pubKey))

    /** The newest list: the cached event, or the copy saved on disk before the relays answer. */
    fun getList(): InstalledSlashCommandsEvent? = listNote.event as? InstalledSlashCommandsEvent ?: settings.backupInstalledSlashCommands

    /** What [flow] settles to: the newest list with its private part decrypted. */
    suspend fun installed(): Set<Address> = getList()?.let { privateLists.mergeTagList(it).installedSlashCommandsSet() }.orEmpty()

    val flow: StateFlow<Set<Address>> =
        listNote
            .flow()
            .metadata.stateFlow
            .map { installed() }
            .flowOn(Dispatchers.IO)
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                getList()?.let { privateLists.mergeTagListPrecached(it).installedSlashCommandsSet() }.orEmpty(),
            )

    /** The notes of the installed definitions, loaded or not. */
    val flowNotes: StateFlow<List<AddressableNote>> =
        flow
            .map { addresses -> addresses.map(cache::getOrCreateAddressableNote) }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The definitions that have loaded, in the list's order. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val definitions: StateFlow<List<SlashCommandEvent>> =
        flowNotes
            .flatMapLatest { notes ->
                if (notes.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    combine(notes.map { it.flow().metadata.stateFlow }) { states -> states.mapNotNull { it.note.event as? SlashCommandEvent } }
                }
            }.distinctUntilChanged()
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The installed definitions [event] invokes; what a definition's `relay` scopes ask is not checked. */
    fun invokedBy(event: Event): List<SlashCommandEvent> = if (event.content.startsWith('/')) definitions.value.filter { it.isInvokedBy(event) } else emptyList()

    suspend fun install(command: AddressBookmark): InstalledSlashCommandsEvent {
        val list = getList()
        return if (list == null) {
            InstalledSlashCommandsEvent.create(command, isPrivate = false, signer = signer)
        } else {
            InstalledSlashCommandsEvent.add(list, command, isPrivate = false, signer = signer)
        }
    }

    suspend fun uninstall(command: Address): InstalledSlashCommandsEvent? = getList()?.let { InstalledSlashCommandsEvent.remove(it, command, signer) }

    init {
        settings.backupInstalledSlashCommands?.let { saved ->
            scope.launch(Dispatchers.IO) { cache.justConsumeMyOwnEvent(saved) }
        }

        scope.launch(Dispatchers.IO) {
            listNote.flow().metadata.stateFlow.collect {
                (it.note.event as? InstalledSlashCommandsEvent)?.let(settings::updateInstalledSlashCommands)
            }
        }
    }
}
