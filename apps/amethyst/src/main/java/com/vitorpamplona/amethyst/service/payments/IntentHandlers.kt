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
package com.vitorpamplona.amethyst.service.payments

import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import com.vitorpamplona.quartz.utils.Log
import java.util.concurrent.ConcurrentHashMap

/**
 * The package-manager questions the hand-off probes ask ([PayToAppAvailability],
 * [WalletAppAvailability]): which installed apps open a URI, which one the system would
 * pick, and that app's icon.
 *
 * **Package visibility.** On Android 11+ every query returns nothing for a scheme the
 * manifest's `<queries>` block does not declare.
 */
object IntentHandlers {
    /**
     * Decoded icons, kept across probes and keyed by package and size: the probes run each
     * time a screen opens, so that resolution stays fresh when the user installs an app and
     * comes back, and re-rasterising the icon each time is the expensive half that answers
     * the same thing.
     */
    private val icons = ConcurrentHashMap<String, ImageBitmap>()

    /**
     * Deliberately carries **no** category. `IntentFilter.matchCategories` returns
     * the first category on the *intent* that the filter lacks, so every category
     * added here narrows the match — a probe carrying `BROWSABLE` would miss any
     * app whose filter declares only `DEFAULT`, and hide a chip that would have
     * opened fine. Paired with `MATCH_DEFAULT_ONLY` in [queryActivities], this
     * resolves exactly the set `startActivity` would.
     */
    fun viewIntent(uri: String) = Intent(Intent.ACTION_VIEW, uri.toUri())

    @Suppress("QueryPermissionsNeeded")
    fun queryActivities(
        pm: PackageManager,
        intent: Intent,
    ): List<ResolveInfo> =
        runCatching {
            // MATCH_DEFAULT_ONLY mirrors startActivity, which implies CATEGORY_DEFAULT.
            // Without it we would list activities the hand-off could never launch.
            pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrDefault(emptyList())

    /**
     * The single app the hand-off would open, or null when the system would show
     * a chooser instead. With several handlers and no user default, Android hands
     * back its own `ResolverActivity` — there is no app to name there, so the
     * caller falls back to a generic label.
     */
    fun defaultActivity(
        pm: PackageManager,
        intent: Intent,
        handlers: List<ResolveInfo>,
    ): ResolveInfo? {
        if (handlers.size == 1) return handlers.first()
        val preferred =
            runCatching { pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) }.getOrNull()
                ?: return null
        val pkg = preferred.packageName()
        if (pkg == "android" || preferred.activityInfo?.name?.contains("ResolverActivity") == true) return null
        return handlers.firstOrNull { it.packageName() == pkg }
    }

    fun label(
        pm: PackageManager,
        info: ResolveInfo,
    ): String? = runCatching { info.loadLabel(pm).toString() }.getOrNull()

    /**
     * minSdk is 26, so any icon may be an `AdaptiveIconDrawable`: a 108x108 canvas
     * whose outer margin the launcher masks away. Rasterising it at the drawn size
     * — rather than at its intrinsic size — is what stops the logo from arriving as
     * a speck floating in that bleed. The circular mask is applied by the
     * composable, matching how a launcher presents the same icon.
     *
     * Blocking: reads the target APK's resources. Call from `Dispatchers.IO`.
     */
    fun loadIcon(
        pm: PackageManager,
        info: ResolveInfo,
        px: Int,
    ): ImageBitmap? {
        val pkg = info.packageName() ?: return null
        icons["$pkg@$px"]?.let { return it }

        return runCatching {
            info.loadIcon(pm).toBitmap(px, px).asImageBitmap()
        }.onSuccess {
            icons["$pkg@$px"] = it
        }.onFailure {
            Log.w("IntentHandlers", "Could not load icon for $pkg", it)
        }.getOrNull()
    }

    fun ResolveInfo.packageName(): String? = activityInfo?.packageName
}
