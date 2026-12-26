# Partial repaint in Skiko's software rendering

Status: ships in our own build of Skiko, for the Linux desktop only (BUILDING.md, "Our Skiko on Linux"), once
`amethyst.skikoFork` is true in `gradle.properties`. **Not submitted to JetBrains yet.**

## Why

When Skiko draws without a GPU it clears, paints and copies the **whole window** for every frame. An
animation of a few pixels therefore costs as much as scrolling. One secret-emoji reaction with its moving
border kept the UI thread at 88-100% while nothing else happened. This concerns every Linux computer
without a usable GPU driver, and all of native Wayland, where Amethyst always drew in software
(see [below](#the-graphics-card-on-wayland)). Windows the GPU draws gain nothing from it.

## What it does

`-Dskiko.rendering.software.partialRepaint=true` (off by default) repaints only where a frame differs from the
previous one. A `DamageTracker` compares which `RenderNode`s two frames draw, where, and whether they changed;
Compose already records each layer into one. If anything outside of the nodes changed it repaints everything.

The patches, to apply in order:

1. **Fix the bounds of a transformed RenderNode**: a bug that was there before. A moved or scaled node
   vanished when its picture was painted through a clip. Stands on its own.
2. **Fall back to 60 Hz if a Linux display has no refresh rate**: virtual displays broke the frame limiter.
   Stands on its own.
3. **Add partial repaint to software rendering**: the feature. Needs the first two.

- `2026-12-25-skiko-partial-repaint/master/`: on Skiko `master` at `070702e`, for JetBrains.
- `amethyst-0.156.1` in <https://github.com/vitorpamplona/skiko>: the same on the `v0.156.1` tag, which
  Amethyst uses today (Compose 1.13.0), plus what builds and releases it.

Compose needs no change.

## Measured in Amethyst

Four cores, no GPU, Xvfb; Wayland is Weston inside of it. The patched 0.156.1, everything else unchanged.

One animated secret-emoji border on screen, nothing else moving, UI thread in % of a core:

| | Before | With partial repaint |
|---|---|---|
| X11 | 88 | 8 |
| Wayland | 100 | 9 |

Scrolling with `scrollBench` (fps, and how busy the UI thread was; X11 is 3 runs each, Wayland 2 before and
3 with it):

| | Before | With partial repaint |
|---|---|---|
| X11, back up | 44-61 fps, 74-89% | 58-63 fps, 63-76% |
| X11, down again | 62-65 fps, 61-80% | 64-66 fps, 53-71% |
| Wayland, back up | 34-46 fps, 100% | 49-55 fps, 78-85% |
| Wayland, down again | 41-53 fps, 100% | 58 fps, 70-71% |

One X11 run with it reported an 8% busy UI thread for "down again", which is not believable, and is left out
of that range. So scrolling gains on Wayland, and on X11 the difference is within the noise. The first scroll
down doesn't gain anywhere: 7-33 fps with and without, as it is spent on compiling, loading and composing.
With the patch the frame rate is also limited to the display's.

Correctness, on the real screen: after scrolling, opening a post, resizing, a popup and changing pages, at
scales 1 and 1.5 (Wayland), the window was compared to itself after a forced full repaint. No missed change;
150 frames in a row were also compared to a full frame inside of the renderer.

Skiko's own AWT tests all pass on master with the property on and off. On 0.156.1 `render text (Linux)`
fails, with the patches and without them.

## The graphics card on Wayland

JBR's Wayland windows can't be drawn on by Skiko, so they go through Swing. JetBrains' Skiko can use OpenGL for
that, but only through an X server (GLX), it made a new Skia context for every frame, which compiles its
shaders and uploads its images again, and it copied the whole window back. So Amethyst asked for the CPU there.

The fork (commit "Draw Swing windows with the GPU on Wayland", only in the `amethyst-0.156.1` branch)

- gets the context from EGL, on the compositor's GPU and with no X server, so it works in the Flatpak too;
- keeps the context and the surface from frame to frame;
- repaints, and copies back, only what changed, with the same code as the CPU path;
- refuses software OpenGL (llvmpipe), so a computer without a usable graphics card stays on the CPU path.

`amethyst.skiko.waylandGpu`, set by `desktopApp/build.gradle.kts` with the fork, makes `WaylandDisplay` leave the
choice to it. `SKIKO_RENDER_API=SOFTWARE` goes back to the CPU.

**Not measured on a graphics card yet**, only that it works: on Mesa's software OpenGL under another name, the app
draws the same as on the CPU (4 pixels of 1200x900 differ in a test page), windows resize and close, and 40
windows in a row leave nothing behind. To try that again without a graphics card, put this in `~/.drirc`:

```xml
<driconf><device><application name="all"><option name="force_gl_renderer" value="Test GPU"/></application></device></driconf>
```

To check on a real one: `_JAVA_OPTIONS=-Dskiko.hardwareInfo.enabled=true` logs the card, and the scroll bench
(`-Damethyst.scrollBench=<dir>`) compares it with `SKIKO_RENDER_API=SOFTWARE` and with "Draw through XWayland".
Worth a look: a laptop with two graphics cards, NVIDIA's own driver, and waking up from sleep.

## Fewer copies on Wayland

A changed area took this way to the compositor: Skia's bitmap, an `int` array, *blended* into Swing's back buffer,
copied to the window, copied to the `wl_shm` buffer. Two steps are gone:

- The fork copies an area with no transparent pixel instead of blending it (checking costs ~0.1 ms a frame).
- `AppWindow` turns off Swing's double buffering for its opaque windows. The JBR shows a frame only when Swing has
  finished painting it, so nothing flickers.

Wayland on the CPU, 2 boots each, taking turns, warm pass: the UI thread's median work per frame went from 13.0
and 16.5 ms to 10.3 and 13.2 ms. The frame rate was at its limit already.

## Windows nobody can see

Wayland doesn't tell a client that its window is minimized or on another workspace, and an animation in it ran at the
full rate. But the compositor stops answering `wl_surface.frame` for it. The fork asks with each frame
(`WaylandVisibility`), and draws 5 frames a second instead of 60 while no answer comes. Tested on Weston: minimized,
hidden and shown again, and a compositor that stops and goes on.

Using the same answers to time the frames was tried and dropped, in two ways:

- Drawing the next frame when the answer comes: a frame that is late for one refresh gets its answer a refresh
  later. In the one run, 13% of the refreshes had no new frame while scrolling; with a timer it was 1-14%.
- Setting the timer right with the answers: no difference, even with a timer made 0.4% too fast (97-99% of the
  refreshes got exactly one frame, 4 runs each way). The JBR already holds a frame back until the compositor
  wants it.

## Moving scrolled pixels: measured, not worth it

A browser moves the painted pixels when a page scrolls. A version of the fork did the same for a list, and repainted
only what the scroll uncovered. It had to cut the UI thread's median work per warm scroll frame by 20%. At a scale of
1 it cut 9 to 15%, on X11 and on Wayland (10 starts without it, 5 with, taking turns): the painting it saves is only
a third of such a frame, and the copy to the window stays. At a scale of 2 it cut about 30%, but the slowest tenth of
the frames gained 3 to 10%. That was too little for 900 lines of mostly native code, so it is not in the fork.

Its tests found three changes that partial repaint itself missed: drawing in a node inside of a rounded clip, and
another layer or another clip around an unchanged node. The fork has the fix, at no measurable cost (5 starts each
way on X11 and Wayland). **The patches for JetBrains below don't have it yet.**

## Submitting it

Skiko asks for a YouTrack issue first (project `SKIKO`), then a pull request to `master`; its
`CONTRIBUTING.md` has the rules. The commit messages already have the release notes it asks for.

```bash
git clone https://github.com/JetBrains/skiko && cd skiko && git checkout -b partial-repaint
git am ../amethyst/desktopApp/plans/2026-12-25-skiko-partial-repaint/master/*.patch
./gradlew -p skiko :awtTest :skiko-platform:awtTest -Dskiko.test.ui.enabled=true
```

Skiko is Apache-2.0, and so are these patches.

After changing a C++ header, run `:cleanCompileJvmBindingsLinuxX64`: Skiko's build doesn't recompile
every file that includes it, and the tests then crash with corrupted memory.

## Limits

- An antialiased edge that the border of a repainted area cuts through can come out slightly different
  (by up to 31 of 255 levels, in a few pixels). Skia rasterizes a clipped edge differently.
- Something animated that isn't in a layer of its own repaints the whole layer it is in. Giving the
  secret-emoji border its own `graphicsLayer` made no difference in the measurement above, where it sat at
  the edge of the window; inside of a note it may.
- Not tested: windows on macOS and Windows (`SkiaSwingLayer` has the same code there), a computer with a real
  display, and playing video.
