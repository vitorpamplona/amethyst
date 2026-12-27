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
package com.vitorpamplona.amethyst.commons.ui.note.creators.location

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.geohash_explainer
import com.vitorpamplona.amethyst.commons.resources.lack_location_permissions
import com.vitorpamplona.amethyst.commons.resources.loading_location
import com.vitorpamplona.amethyst.commons.resources.location_change_place
import com.vitorpamplona.amethyst.commons.resources.location_pick_on_map
import com.vitorpamplona.amethyst.commons.resources.location_picker_use_mine
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerActionTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerHelpText
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileSpacing
import com.vitorpamplona.amethyst.commons.ui.note.platform.LoadCityName
import com.vitorpamplona.amethyst.commons.ui.platform.GeohashLocationPickerDialog
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * The location option's tiles. The post carries the device's GPS location ([RequestDeviceLocation])
 * unless the user picks a place on the map ([GeohashLocationPickerDialog]), stored in
 * [ILocationGrabber.pickedGeoHash], which each composer's build step then prefers over the live
 * GPS fix. Picking a place also skips the GPS permission prompt.
 *
 * The place is a tile that opens the map; with a picked place, a second tile goes back to the
 * device's location. [innerContent] is a slot for composer-specific tiles rendered after them
 * (e.g. the "location-exclusive post" switch). No header: [LocationOptionCard] gives it one.
 */
@Composable
fun GeoHashPostSection(
    model: ILocationGrabber,
    innerContent: @Composable () -> Unit = {},
) {
    var showPicker by remember { mutableStateOf(false) }
    val picked = model.pickedGeoHash

    if (picked == null) RequestDeviceLocation(model)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ComposerTileSpacing)) {
        val location by model.locationFlow().collectAsStateWithLifecycle()
        val geohash = picked ?: (location as? LocationResult.Success)?.geoHash?.toString()
        val label = stringRes(if (picked != null) Res.string.location_change_place else Res.string.location_pick_on_map)

        if (geohash != null) {
            LoadCityName(
                geohashStr = geohash,
                onLoading = { PlaceTile(label, "#$geohash") { showPicker = true } },
            ) { place ->
                PlaceTile(label, if (place == geohash) "#$geohash" else place) { showPicker = true }
            }
        } else {
            val status = stringRes(if (location == LocationResult.LackPermission) Res.string.lack_location_permissions else Res.string.loading_location)
            PlaceTile(label, status) { showPicker = true }
        }

        if (picked != null) {
            ComposerActionTile(
                label = stringRes(Res.string.location_picker_use_mine),
                icon = MaterialSymbols.MyLocation,
                onClick = { model.pickedGeoHash = null },
                trailing = {},
            )
        }

        ComposerHelpText(stringRes(Res.string.geohash_explainer))

        innerContent()
    }

    if (showPicker) {
        GeohashLocationPickerDialog(
            initialGeohash = picked,
            onDismiss = { showPicker = false },
            onConfirm = { cell ->
                model.pickedGeoHash = cell
                showPicker = false
            },
        )
    }
}

@Composable
private fun PlaceTile(
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    ComposerActionTile(label = label, value = value, icon = MaterialSymbols.LocationOn, onClick = onClick)
}
