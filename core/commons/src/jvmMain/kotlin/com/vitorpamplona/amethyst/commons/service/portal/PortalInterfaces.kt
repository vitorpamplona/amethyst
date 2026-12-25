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
package com.vitorpamplona.amethyst.commons.service.portal

import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.DBusMemberName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant

// The two D-Bus interfaces of the XDG file chooser portal, as dbus-java proxies them. Their
// names are the wire names, so ProGuard must keep this package (apps/desktopApp/compose-rules.pro).
// Spec: https://flatpak.github.io/xdg-desktop-portal/docs/doc-org.freedesktop.portal.FileChooser.html

/** `org.freedesktop.portal.FileChooser` on `/org/freedesktop/portal/desktop`. */
@DBusInterfaceName("org.freedesktop.portal.FileChooser")
@JvmSuppressWildcards
interface FileChooserInterface : DBusInterface {
    /** Starts an open dialog; the answer arrives as [RequestInterface.Response] on the returned path. */
    @DBusMemberName("OpenFile")
    fun openFile(
        parentWindow: String,
        title: String,
        options: Map<String, Variant<*>>,
    ): DBusPath

    /** Starts a save dialog; the answer arrives as [RequestInterface.Response] on the returned path. */
    @DBusMemberName("SaveFile")
    fun saveFile(
        parentWindow: String,
        title: String,
        options: Map<String, Variant<*>>,
    ): DBusPath
}

/** `org.freedesktop.portal.Request`: one dialog in flight, on the path a call returned. */
@DBusInterfaceName("org.freedesktop.portal.Request")
@JvmSuppressWildcards
interface RequestInterface : DBusInterface {
    /** Closes the dialog; no [Response] follows. */
    @DBusMemberName("Close")
    fun close()

    /** The dialog's answer: [response] 0 chose, 1 cancelled, 2 ended some other way. */
    class Response(
        path: String,
        val response: UInt32,
        val results: Map<String, Variant<*>>,
    ) : DBusSignal(path, response, results)
}

/** One pattern of a filter, `(us)`: [kind] 0 is a glob (`*.png`), 1 a MIME type (`image/png`). */
class FilterPattern(
    @field:Position(0) val kind: UInt32,
    @field:Position(1) val pattern: String,
) : Struct()

/** One named filter of the dialog, `(sa(us))`. */
class Filter(
    @field:Position(0) val name: String,
    @field:Position(1) val patterns: List<FilterPattern>,
) : Struct()
