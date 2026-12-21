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
package com.vitorpamplona.amethyst.commons.marmot

import com.vitorpamplona.amethyst.commons.model.marmot.PostQuantumSuiteSwitch
import com.vitorpamplona.amethyst.commons.util.createNewFileQuietly
import com.vitorpamplona.amethyst.commons.util.deleteQuietly
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import okio.FileSystem
import okio.Path

/**
 * The per-account post-quantum suite setting, on unless its marker file exists:
 *
 * ```
 * <accountDir>/marmot_post_quantum.off
 * ```
 *
 * On by default for every account, new or old. `amy` keeps the same file in its account's Marmot
 * directory, so a test drives the app's code path.
 */
class MarmotPostQuantumSuiteSwitch(
    dir: Path,
    private val fileSystem: FileSystem = platformFileSystem,
) : PostQuantumSuiteSwitch {
    private val marker = dir / FILE_NAME

    override fun isEnabled(): Boolean = !fileSystem.exists(marker)

    override fun setEnabled(enabled: Boolean) {
        if (enabled) {
            if (fileSystem.exists(marker) && !fileSystem.deleteQuietly(marker)) throw IllegalStateException("could not delete $marker")
        } else if (!fileSystem.exists(marker) && !fileSystem.createNewFileQuietly(marker) && !fileSystem.exists(marker)) {
            throw IllegalStateException("could not create $marker")
        }
    }

    companion object {
        const val FILE_NAME = "marmot_post_quantum.off"
    }
}
