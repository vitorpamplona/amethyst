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

import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add_location
import com.vitorpamplona.amethyst.commons.resources.lack_location_permissions
import com.vitorpamplona.amethyst.commons.resources.loading_location
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionCard
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * The location option's card: the geohash the post carries ("#u4pru · ~5 km"); [extra] adds a
 * screen's own tiles (location-exclusive) after the place.
 */
@Composable
fun LocationOptionCard(
    model: ILocationGrabber,
    onRemove: () -> Unit,
    extra: @Composable () -> Unit = {},
) {
    val picked = model.pickedGeoHash
    // Only listen to the device while no map pick replaces it: the flow is gated on subscribers,
    // so collecting it keeps the OS location request alive.
    val location = if (picked == null) model.locationFlow().collectAsStateWithLifecycle().value else null
    // The map pick wins over the GPS fix, as in each composer's build step.
    val geohash = picked ?: (location as? LocationResult.Success)?.geoHash?.toString()
    ComposerOptionCard(
        icon = MaterialSymbols.LocationOn,
        title = stringRes(Res.string.add_location),
        summary =
            if (geohash != null) {
                "#$geohash · " + GeohashPickerDefaults.nearestLevel(geohash.length).areaSize()
            } else if (location == LocationResult.LackPermission) {
                stringRes(Res.string.lack_location_permissions)
            } else {
                stringRes(Res.string.loading_location)
            },
        onRemove = onRemove,
    ) {
        GeoHashPostSection(model, location, extra)
    }
}
