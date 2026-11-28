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
package com.vitorpamplona.amethyst.commons.muteSets

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetCreation
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEditResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordRules
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.MuteSetSubscriptionResult
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The form that creates one of the account's mute sets, or renames the set [identifier] and edits
 * its description. Creating also subscribes the account to the new set ("Hide these for me too").
 */
@Stable
class MuteSetMetadataViewModel(
    private val account: Account,
    /** Null to create a set; otherwise the `d` tag of the set to rename. */
    val identifier: String?,
    private val launchSigner: SignerLauncher,
) : ViewModel() {
    constructor(accountViewModel: BaseAccountViewModel, identifier: String?) :
        this(accountViewModel.account, identifier, accountViewModel.signerLauncher())

    val isNewList: Boolean get() = identifier == null

    var name by mutableStateOf("")
    var description by mutableStateOf("")

    /** "Start from my hidden words": off by default, since it publishes words that are private today. */
    var startFromHiddenWords by mutableStateOf(false)

    /** True from Create or Save until the write ends; after a create it stays true, since the form is leaving. */
    var isSaving by mutableStateOf(false)
        private set

    val canSave: Boolean get() = name.isNotBlank() && !isSaving

    /**
     * The account's own hidden words as the new set would hold them, after [MuteSetWordRules.sanitize]:
     * the count the form promises is the count that is copied.
     */
    val wordsToCopy: StateFlow<List<String>> =
        if (identifier == null) {
            account.hiddenUsers.flow
                // The state also changes with the spam users, about once a second while a feed loads.
                .map { it.hiddenWords }
                .distinctUntilChanged()
                .map(MuteSetWordRules::sanitize)
                .stateIn(viewModelScope, SharingStarted.Eagerly, MuteSetWordRules.sanitize(account.hiddenUsers.flow.value.hiddenWords))
        } else {
            MutableStateFlow(emptyList())
        }

    init {
        if (identifier != null) {
            // The set may not have loaded yet when the form opens: fill the fields when it does,
            // unless the user has started typing.
            viewModelScope.launch {
                val set =
                    account.ownedMuteSets.flow
                        .mapNotNull { sets -> sets.firstOrNull { it.identifier == identifier } }
                        .first()
                if (name.isEmpty() && description.isEmpty()) {
                    name = set.title.orEmpty()
                    description = set.description.orEmpty()
                }
            }
        }
    }

    /**
     * Creates or renames, then hands [onSaved] the outcome, on the signer's thread. A created set
     * whose subscription failed still reaches [onSaved], so the editor opens, and the signer's
     * error is reported after it.
     */
    fun save(onSaved: (MuteSetFormOutcome) -> Unit) {
        if (!canSave) return
        isSaving = true
        // Read on the tap, not on the signer's thread, so what is sent is what the user saw.
        val title = name
        val description = description.ifBlank { null }
        val words = if (identifier == null && startFromHiddenWords) wordsToCopy.value else emptyList()
        launchSigner {
            var leaving = false
            try {
                val outcome = saveNow(title, description, words)
                leaving = outcome is MuteSetFormOutcome.Created
                onSaved(outcome)
                if (outcome is MuteSetFormOutcome.Created) outcome.subscription.throwIfFailed()
            } finally {
                if (!leaving) isSaving = false
            }
        }
    }

    /** One create or rename. A signer that refuses the set itself throws, as every signed edit does. */
    private suspend fun saveNow(
        title: String,
        description: String?,
        words: List<String>,
    ): MuteSetFormOutcome {
        if (identifier == null) {
            return when (val created = account.createMuteSetAndSubscribe(title, description, words)) {
                is MuteSetCreation.Created -> MuteSetFormOutcome.Created(created.set.dTag(), created.subscription)
                is MuteSetCreation.NotCreated -> MuteSetFormOutcome.NotSaved
            }
        }
        return when (account.renameMuteSet(identifier, title, description)) {
            is MuteSetEditResult.Signed, MuteSetEditResult.Unchanged -> MuteSetFormOutcome.Saved
            MuteSetEditResult.NotFound, MuteSetEditResult.BlankTitle, is MuteSetEditResult.WordRefused -> MuteSetFormOutcome.NotSaved
        }
    }
}

/** What Create or Save on the mute set form did. */
sealed interface MuteSetFormOutcome {
    /** A new set, [identifier], was published; [subscription] is the "Hide these for me too" write that followed. */
    data class Created(
        val identifier: String,
        val subscription: MuteSetSubscriptionResult,
    ) : MuteSetFormOutcome

    /** The set was renamed, or already had that name and description. */
    data object Saved : MuteSetFormOutcome

    /** Nothing was signed: a blank name, or a set to rename that is not in the cache. */
    data object NotSaved : MuteSetFormOutcome
}
