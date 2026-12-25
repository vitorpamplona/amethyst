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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepositories.grasp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vitorpamplona.amethyst.commons.nip34Git.DEFAULT_GRASP_RELAYS
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.default_relays_longer
import com.vitorpamplona.amethyst.commons.resources.grasp_section
import com.vitorpamplona.amethyst.commons.ui.components.SetDialogToEdgeToEdge
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.SavingTopBar
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.grasp.GraspRelayList
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.grasp.GraspRelayListViewModel
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.StdVertSpacer
import com.vitorpamplona.amethyst.commons.ui.theme.imageModifier
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.features.git.resources.grasp_servers_not_found_editing
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import com.vitorpamplona.amethyst.features.git.resources.Res as GitRes

/**
 * Edits the GRASP server list and publishes it as a kind 10317. With no list yet it starts from
 * ngit's defaults, the servers the app already asks, so Save keeps what the user sees today.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddGraspRelayListDialog(
    onClose: () -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val postViewModel: GraspRelayListViewModel = rememberViewModel { GraspRelayListViewModel() }

    postViewModel.init(accountViewModel)

    LaunchedEffect(postViewModel, accountViewModel.account) {
        postViewModel.load()
        if (postViewModel.relays.value.isEmpty() && !accountViewModel.account.graspRelayList.hasListFlow.value) {
            postViewModel.resetToDefaults()
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        SetDialogToEdgeToEdge()
        Scaffold(
            topBar = {
                SavingTopBar(
                    titleRes = Res.string.grasp_section,
                    onCancel = {
                        postViewModel.clear()
                        onClose()
                    },
                    onPost = {
                        postViewModel.createUnlessAlreadyPublished()
                        onClose()
                    },
                )
            },
        ) { pad ->
            Column(
                modifier = Modifier.padding(16.dp, pad.calculateTopPadding(), 16.dp, pad.calculateBottomPadding()),
                verticalArrangement = Arrangement.SpaceAround,
            ) {
                Card(modifier = MaterialTheme.colorScheme.imageModifier) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text =
                                stringRes(
                                    GitRes.string.grasp_servers_not_found_editing,
                                    DEFAULT_GRASP_RELAYS.joinToString("\n") { " - ${it.displayUrl()}" },
                                ),
                        )

                        Spacer(modifier = StdVertSpacer)

                        OutlinedButton(onClick = { postViewModel.resetToDefaults() }) {
                            Text(stringRes(Res.string.default_relays_longer))
                        }
                    }
                }

                GraspRelayList(postViewModel, accountViewModel, onClose, nav)
            }
        }
    }
}
