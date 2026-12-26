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
package com.vitorpamplona.amethyst.commons.ui.privacylock

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.vitorpamplona.amethyst.commons.privacylock.LockScope
import com.vitorpamplona.amethyst.commons.privacylock.PrivacyLockSettings
import com.vitorpamplona.amethyst.commons.privacylock.enabledFor
import com.vitorpamplona.amethyst.commons.privacylock.isLockedOut
import com.vitorpamplona.amethyst.commons.privacylock.recordFailedUnlock
import com.vitorpamplona.amethyst.commons.privacylock.resetFailedUnlocks
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The web unlocks with an app password, as the desktop does: a page has no device-credential prompt
 * to borrow. Only the password's hash is stored ([BrowserPasswordHasher]).
 */
@Composable
actual fun rememberPrivacyLockPrompter(settings: PrivacyLockSettings): CredentialPrompter = remember(settings) { PasswordPrompter(settings) }

// One guess at a time, whichever screen asks: hashing suspends, and guesses running side by side
// would all start before the first miss is counted.
private val oneGuessAtATime = Mutex()

private class PasswordPrompter(
    private val settings: PrivacyLockSettings,
) : CredentialPrompter {
    override val available: Boolean get() = settings.passwordHashed.value != null

    override val usesPassword: Boolean = true

    override suspend fun prompt(): PromptResult = PromptResult.Unavailable

    override suspend fun verifyPassword(password: CharArray): PromptResult =
        oneGuessAtATime.withLock {
            val stored = settings.passwordHashed.value ?: return@withLock PromptResult.Unavailable
            checked(password, stored)
        }

    /**
     * Checks [password] against [stored] under the shared backoff, so the settings screen is no
     * faster a way to guess than the lock screen: refused while locked out, every miss counted.
     * A browser that can't hash fails too, never opens and never reports [PromptResult.Unavailable],
     * which would release the lock.
     */
    private suspend fun checked(
        password: CharArray,
        stored: String,
    ): PromptResult {
        if (settings.isLockedOut(TimeUtils.nowMillis())) return PromptResult.TemporaryLockout
        return when (BrowserPasswordHasher.verify(password, stored)) {
            true -> {
                settings.resetFailedUnlocks()
                PromptResult.Success
            }

            false -> {
                settings.recordFailedUnlock(TimeUtils.nowMillis())
                PromptResult.Failed
            }

            null -> {
                PromptResult.Failed
            }
        }
    }

    override suspend fun changePassword(
        current: CharArray?,
        new: CharArray?,
    ): PromptResult =
        oneGuessAtATime.withLock {
            val stored = settings.passwordHashed.value
            if (stored != null) {
                val result = if (current == null) PromptResult.Failed else checked(current, stored)
                if (result != PromptResult.Success) return@withLock result
            }
            if (new == null) {
                // Nothing could unlock them any more: every lock goes off with the password.
                LockScope.entries.forEach { if (settings.enabledFor(it).value) settings.setScopeLocked(it, false) }
                settings.setPasswordHashed(null)
            } else {
                settings.setPasswordHashed(BrowserPasswordHasher.hash(new) ?: return@withLock PromptResult.Failed)
            }
            PromptResult.Success
        }
}
