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
package com.vitorpamplona.amethyst.desktop.platform

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.vitorpamplona.quartz.utils.Log

/** What a touchscreen reports, in the order it happened. Positions are in the surface's own units. */
internal sealed interface TouchEvent {
    /** [surface] is the `wl_surface*` touched; [serial] proves to the compositor that the user acted. */
    data class Down(
        val finger: Int,
        val surface: Long,
        val x: Double,
        val y: Double,
        val time: Long,
        val serial: Long,
    ) : TouchEvent

    data class Motion(
        val finger: Int,
        val x: Double,
        val y: Double,
        val time: Long,
    ) : TouchEvent

    data class Up(
        val finger: Int,
        val time: Long,
    ) : TouchEvent

    /** The compositor took every finger over for a gesture of its own. */
    data object Cancel : TouchEvent
}

/** The events the compositor groups as one moment, on a thread of [WaylandTouchscreen]'s own. */
internal fun interface TouchFrameListener {
    fun onTouchFrame(
        touchscreen: Long,
        events: List<TouchEvent>,
    )
}

/**
 * Reads the touchscreen from the compositor, which the JetBrains Runtime does not: its `WLToolkit` asks
 * the seat for the pointer and the keyboard, and never for touch.
 *
 * It speaks through the runtime's own connection, since touch is reported only to the client that owns
 * the window, with an event queue of its own: libwayland lets several threads read one connection, each
 * getting its queue's events, as long as they take turns the way `wl_display_dispatch_queue` and the
 * runtime's reader both do. The runtime's queue and objects are left alone.
 */
internal class WaylandTouchscreen private constructor(
    private val display: Pointer,
    private val wayland: WaylandClient,
    private val listener: TouchFrameListener,
) {
    private val library = NativeLibrary.getInstance(LIBRARY)
    private val registryInterface = library.getGlobalVariableAddress("wl_registry_interface")
    private val seatInterface = library.getGlobalVariableAddress("wl_seat_interface")
    private val touchInterface = library.getGlobalVariableAddress("wl_touch_interface")

    // By the registry's name for each. libwayland holds only the native side of a callback: the seats
    // and the registry's handler must stay reachable from here.
    private val seats = HashMap<Int, Seat>()
    private val registryEvents = Dispatcher { _, _, opcode, _, args -> handle { onRegistryEvent(opcode, args) } }
    private lateinit var registry: Pointer

    private fun run() {
        val queue = checkNotNull(wayland.wl_display_create_queue(display)) { "no event queue" }
        // A wrapper, so the registry is born on this queue and none of its events go to the runtime's.
        val wrapper = checkNotNull(wayland.wl_proxy_create_wrapper(display)) { "no display wrapper" }
        wayland.wl_proxy_set_queue(wrapper, queue)
        registry = checkNotNull(wayland.wl_proxy_marshal_array_constructor(wrapper, DISPLAY_GET_REGISTRY, arguments(1), registryInterface)) { "no registry" }
        wayland.wl_proxy_wrapper_destroy(wrapper)
        wayland.wl_proxy_add_dispatcher(registry, registryEvents, null, null)
        while (wayland.wl_display_dispatch_queue(display, queue) >= 0) {
            // Each turn waits for events and hands them to the dispatchers.
        }
        // The compositor is gone, or dropped the app: the runtime finds out the same way and says so.
        Log.i(TAG) { "The connection closed" }
    }

    private fun onRegistryEvent(
        opcode: Int,
        args: Pointer,
    ) {
        val name = args.getInt(0)
        when (opcode) {
            REGISTRY_GLOBAL -> {
                if (args.getPointer(ARGUMENT).getString(0) != "wl_seat") return
                val version = args.getInt(2 * ARGUMENT).coerceAtMost(SEAT_VERSION)
                val request = arguments(4)
                request.setInt(0, name)
                // The interface's first field is its name.
                request.setPointer(ARGUMENT, seatInterface.getPointer(0))
                request.setInt(2 * ARGUMENT, version)
                val seat = wayland.wl_proxy_marshal_array_constructor_versioned(registry, REGISTRY_BIND, request, seatInterface, version) ?: return
                seats[name] = Seat(seat, version)
            }

            REGISTRY_GLOBAL_REMOVE -> {
                seats.remove(name)?.close()
            }
        }
    }

    private inner class Seat(
        private val proxy: Pointer,
        private val version: Int,
    ) {
        private var touch: Pointer? = null
        private val frame = ArrayList<TouchEvent>()
        private val seatEvents = Dispatcher { _, _, opcode, _, args -> handle { onSeatEvent(opcode, args) } }
        private val touchEvents = Dispatcher { _, _, opcode, _, args -> handle { onTouchEvent(opcode, args) } }

        init {
            wayland.wl_proxy_add_dispatcher(proxy, seatEvents, null, null)
        }

        private fun onSeatEvent(
            opcode: Int,
            args: Pointer,
        ) {
            if (opcode != SEAT_CAPABILITIES) return
            // Comes again whenever a device is plugged in or out.
            val hasTouch = args.getInt(0) and SEAT_CAPABILITY_TOUCH != 0
            if (hasTouch && touch == null) {
                touch =
                    wayland.wl_proxy_marshal_array_constructor(proxy, SEAT_GET_TOUCH, arguments(1), touchInterface)?.also {
                        wayland.wl_proxy_add_dispatcher(it, touchEvents, null, null)
                        Log.i(TAG) { "Listening to the touchscreen" }
                    }
            } else if (!hasTouch) {
                releaseTouch()
            }
        }

        private fun onTouchEvent(
            opcode: Int,
            args: Pointer,
        ) {
            when (opcode) {
                TOUCH_DOWN -> {
                    frame +=
                        TouchEvent.Down(
                            serial = args.uint(0),
                            time = args.uint(1),
                            // Null when the window closed meanwhile.
                            surface = Pointer.nativeValue(args.getPointer(2 * ARGUMENT)),
                            finger = args.getInt(3 * ARGUMENT),
                            x = args.fixed(4),
                            y = args.fixed(5),
                        )
                }

                TOUCH_UP -> {
                    frame += TouchEvent.Up(time = args.uint(1), finger = args.getInt(2 * ARGUMENT))
                }

                TOUCH_MOTION -> {
                    frame += TouchEvent.Motion(time = args.uint(0), finger = args.getInt(ARGUMENT), x = args.fixed(2), y = args.fixed(3))
                }

                TOUCH_FRAME -> {
                    flush()
                }

                // No frame follows this one.
                TOUCH_CANCEL -> {
                    frame += TouchEvent.Cancel
                    flush()
                }
            }
        }

        private fun flush() {
            if (frame.isEmpty()) return
            listener.onTouchFrame(Pointer.nativeValue(proxy), frame.toList())
            frame.clear()
        }

        private fun releaseTouch() {
            val old = touch ?: return
            touch = null
            if (version >= TOUCH_RELEASE_SINCE) wayland.wl_proxy_marshal_array(old, TOUCH_RELEASE, null)
            wayland.wl_proxy_destroy(old)
            frame += TouchEvent.Cancel
            flush()
        }

        fun close() {
            releaseTouch()
            if (version >= SEAT_RELEASE_SINCE) wayland.wl_proxy_marshal_array(proxy, SEAT_RELEASE, null)
            wayland.wl_proxy_destroy(proxy)
        }
    }

    /** An exception must not cross into libwayland. */
    private inline fun handle(block: () -> Unit): Int {
        try {
            block()
        } catch (e: Exception) {
            Log.w(TAG, "Could not read a touch event", e)
        }
        return 0
    }

    /** A `union wl_argument[count]`, zeroed: what a new object's own argument must be. */
    private fun arguments(count: Int) = Memory(count * ARGUMENT).apply { clear() }

    private fun Pointer.uint(index: Int): Long = getInt(index * ARGUMENT).toLong() and 0xFFFFFFFFL

    /** Wayland's fixed-point numbers: 24 bits, and 8 after the point. */
    private fun Pointer.fixed(index: Int): Double = getInt(index * ARGUMENT) / 256.0

    companion object {
        private const val TAG = "WaylandTouchscreen"
        private const val LIBRARY = "libwayland-client.so.0"

        /** Starts listening on the connection [display], a `wl_display*` that stays open as long as the app. */
        fun listen(
            display: Long,
            listener: TouchFrameListener,
        ) {
            val wayland = Native.load(LIBRARY, WaylandClient::class.java)
            val touchscreen = WaylandTouchscreen(Pointer(display), wayland, listener)
            Thread({
                try {
                    touchscreen.run()
                } catch (e: IllegalStateException) {
                    Log.w(TAG, "The touchscreen won't work", e)
                }
            }, TAG).apply { isDaemon = true }.start()
        }

        /** `sizeof(union wl_argument)`: it holds a pointer. */
        private const val ARGUMENT = 8L

        // wayland.xml: each interface's requests and events count from 0 in the order they are declared.
        private const val DISPLAY_GET_REGISTRY = 1
        private const val REGISTRY_BIND = 0
        private const val REGISTRY_GLOBAL = 0
        private const val REGISTRY_GLOBAL_REMOVE = 1
        private const val SEAT_GET_TOUCH = 2
        private const val SEAT_RELEASE = 3
        private const val SEAT_CAPABILITIES = 0
        private const val SEAT_CAPABILITY_TOUCH = 4
        private const val TOUCH_RELEASE = 0
        private const val TOUCH_DOWN = 0
        private const val TOUCH_UP = 1
        private const val TOUCH_MOTION = 2
        private const val TOUCH_FRAME = 3
        private const val TOUCH_CANCEL = 4

        /** The newest version this needs: 5 adds `wl_seat.release`, 3 `wl_touch.release`. */
        private const val SEAT_VERSION = 5
        private const val SEAT_RELEASE_SINCE = 5
        private const val TOUCH_RELEASE_SINCE = 3
    }
}

/** `wl_dispatcher_func_t`: one function for every event of an object, instead of a struct of them. */
internal fun interface Dispatcher : Callback {
    fun invoke(
        implementation: Pointer?,
        target: Pointer?,
        opcode: Int,
        message: Pointer?,
        args: Pointer,
    ): Int
}

/** The parts of libwayland-client used here: the array forms, since its usual calls are C macros. */
@Suppress("FunctionName", "ktlint:standard:function-naming")
internal interface WaylandClient : Library {
    fun wl_display_create_queue(display: Pointer): Pointer?

    fun wl_display_dispatch_queue(
        display: Pointer,
        queue: Pointer,
    ): Int

    fun wl_proxy_create_wrapper(proxy: Pointer): Pointer?

    fun wl_proxy_wrapper_destroy(wrapper: Pointer)

    fun wl_proxy_set_queue(
        proxy: Pointer,
        queue: Pointer,
    )

    fun wl_proxy_marshal_array(
        proxy: Pointer,
        opcode: Int,
        args: Pointer?,
    )

    fun wl_proxy_marshal_array_constructor(
        proxy: Pointer,
        opcode: Int,
        args: Pointer,
        type: Pointer,
    ): Pointer?

    fun wl_proxy_marshal_array_constructor_versioned(
        proxy: Pointer,
        opcode: Int,
        args: Pointer,
        type: Pointer,
        version: Int,
    ): Pointer?

    fun wl_proxy_add_dispatcher(
        proxy: Pointer,
        dispatcher: Dispatcher,
        implementation: Pointer?,
        data: Pointer?,
    ): Int

    fun wl_proxy_destroy(proxy: Pointer)
}
