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
package com.vitorpamplona.amethyst.commons.devices.desktop

import com.vitorpamplona.amethyst.commons.claudecode.containers.AgentContainers
import com.vitorpamplona.amethyst.commons.claudecode.containers.ContainerRuntime
import com.vitorpamplona.amethyst.commons.devices.BackendSnapshot
import com.vitorpamplona.amethyst.commons.devices.DesktopSetup
import com.vitorpamplona.amethyst.commons.devices.DeviceBackend
import com.vitorpamplona.amethyst.commons.devices.DeviceDriver
import com.vitorpamplona.amethyst.commons.devices.DeviceInfo
import com.vitorpamplona.amethyst.commons.devices.DeviceKind
import com.vitorpamplona.amethyst.commons.devices.DevicePlatform
import com.vitorpamplona.amethyst.commons.devices.DeviceStatus
import com.vitorpamplona.amethyst.commons.devices.StartOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Desktop screens agents can look at and drive without the user's own: the virtual displays of
 * container workstreams (Xvfb, where `tools/desktop-run` draws an app), and the windows of Compose
 * desktop apps drawn off screen ([OffscreenProtocol]) on this computer. Neither is started here:
 * they show up when an app opens one, and go with it.
 */
class DesktopBackend(
    private val findRuntime: () -> ContainerRuntime? = { ContainerRuntime.find() },
    private val offscreenDir: File = OffscreenProtocol.dir(),
) : DeviceBackend {
    override val platform = DevicePlatform.DESKTOP

    private val drivers = ConcurrentHashMap<String, DeviceDriver>()

    @Volatile
    private var runtime: ContainerRuntime? = null

    private fun runtime() = runtime ?: findRuntime()?.also { runtime = it }

    override fun claims(serial: String): Boolean = serial.startsWith(DISPLAY) || serial.startsWith(OFFSCREEN)

    override suspend fun refresh(): BackendSnapshot =
        withContext(Dispatchers.IO) {
            val runtime = runtime()
            var error: String? = null
            val displays =
                try {
                    if (runtime != null) containerDisplays(runtime) else emptyList()
                } catch (e: IOException) {
                    error = e.message
                    emptyList()
                }
            val windows = offscreenWindows()
            val seen = (displays + windows).map { it.serial }.toSet()
            drivers.keys.retainAll(seen)
            BackendSnapshot(displays + windows, emptyList(), DesktopSetup(containerRuntime = runtime != null, offscreen = windows.isNotEmpty(), error = error))
        }

    /** Each running container workstream's X displays: one per chat that started a desktop app. */
    private fun containerDisplays(runtime: ContainerRuntime): List<DeviceInfo> =
        runtime.list(AgentContainers.LABEL).filter { it.state == "running" }.flatMap { c ->
            val workstream = c.labels[AgentContainers.LABEL] ?: return@flatMap emptyList()
            val sockets = runtime.exec(c.name, listOf("ls", "/tmp/.X11-unix"), timeoutSeconds = 10)
            if (!sockets.ok) return@flatMap emptyList()
            sockets.output.lines().mapNotNull { it.trim().removePrefix("X").toIntOrNull() }.map { n ->
                DeviceInfo(
                    serial = "$DISPLAY${c.name}:$n",
                    name = "Linux desktop :$n",
                    platform = DevicePlatform.DESKTOP,
                    kind = DeviceKind.DISPLAY,
                    status = DeviceStatus.ONLINE,
                    osVersion = "Xvfb in $workstream",
                    liveStream = true,
                    agentAllowed = true,
                    owner = workstream,
                    ownerLabel = workstream,
                    canReadCrashes = false,
                )
            }
        }

    /** The off-screen windows of apps on this computer that are still running. */
    private fun offscreenWindows(): List<DeviceInfo> =
        offscreenDir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { file ->
            val reg =
                try {
                    OffscreenProtocol.json.decodeFromString<OffscreenProtocol.Registration>(file.readText())
                } catch (_: Exception) {
                    return@mapNotNull null
                }
            if (ProcessHandle.of(reg.pid).map { it.isAlive }.orElse(false) != true) {
                if (!file.delete()) file.deleteOnExit()
                return@mapNotNull null
            }
            drivers.computeIfAbsent("$OFFSCREEN${reg.port}") { OffscreenDriver(it, reg.port, reg.token) }
            DeviceInfo(
                serial = "$OFFSCREEN${reg.port}",
                name = reg.title,
                platform = DevicePlatform.DESKTOP,
                kind = DeviceKind.OFFSCREEN,
                status = DeviceStatus.ONLINE,
                osVersion = "Off screen · ${reg.width}×${reg.height}",
                liveStream = false,
                agentAllowed = true,
                canReadCrashes = false,
            )
        }

    override suspend fun start(
        id: String,
        options: StartOptions,
        owner: String?,
        ownerLabel: String?,
    ): String = throw IOException(NOT_STARTED)

    override suspend fun stop(serial: String) = throw IOException(NOT_STARTED)

    override suspend fun reset(serial: String): String = throw IOException(NOT_STARTED)

    override suspend fun connection(serial: String): DeviceDriver =
        drivers.getOrPut(serial) {
            when {
                serial.startsWith(DISPLAY) -> {
                    val rest = serial.removePrefix(DISPLAY)
                    val container = rest.substringBeforeLast(':')
                    val display = rest.substringAfterLast(':').toIntOrNull() ?: throw IOException("Not a display: $serial")
                    ContainerDisplayDriver(serial, runtime() ?: throw IOException("No container runtime"), container, display)
                }

                else -> {
                    throw IOException("That window is gone")
                }
            }
        }

    override fun releaseOwner(owner: String) = Unit

    override fun shutdown() {
        drivers.values.forEach { (it as? AutoCloseable)?.close() }
        drivers.clear()
    }

    companion object {
        const val DISPLAY = "display:"
        const val OFFSCREEN = "offscreen:"
        const val NOT_STARTED = "Desktop screens appear when an app opens one (tools/desktop-run in a container, or an app with AMETHYST_OFFSCREEN=1): they aren't started from here"
    }
}
