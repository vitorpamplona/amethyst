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
package com.vitorpamplona.amethyst.cli

/** The environment variables that decide which key, folder and store a run uses. */
object Env {
    /** The key of this run, when no option names one ([OneOffKey]). */
    const val SECRET_KEY = "AMY_SECRET_KEY"

    /** The password of a key given as `ncryptsec` ([com.vitorpamplona.amethyst.cli.secrets.KeyPassword]). */
    const val KEY_PASSWORD = "AMY_KEY_PASSWORD"

    /** The folder that holds all of amy's state, in place of `~/.amy` ([DataDir.DEFAULT_ROOT]). */
    const val HOME = "AMY_HOME"

    /** Stands in for the process's environment, which a test can't change. */
    internal var read: (String) -> String? = System::getenv

    /** The variable [name], or null when it is unset or blank. */
    operator fun get(name: String): String? = read(name)?.takeUnless { it.isBlank() }
}
