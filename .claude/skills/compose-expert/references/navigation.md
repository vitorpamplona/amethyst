# Navigation 3 in the shared UI

Amethyst runs JetBrains' multiplatform Navigation 3 (`jetbrains-navigation3-ui` and
`jetbrains-lifecycle-viewmodel-navigation3` in `gradle/libs.versions.toml`). The app owns the back
stack as plain snapshot state and `NavDisplay` renders it. There is no `NavController`, no
`NavHost` and no navigation graph. Android and Desktop run the same code.

## Files

`core/commons/…` = `core/commons/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/`,
`core/commonsUI/…` = `core/commonsUI/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/`.

| File | Role |
|------|------|
| `core/commons/…/model/navigation/Routes.kt` | `@Serializable sealed class Route`: every destination and its arguments |
| `core/commons/…/model/navigation/NavBackStacks.kt` | `NavBackStacks`: the window's current `NavModel`, layout switches, saving (headless) |
| `core/commons/…/model/navigation/NavModel.kt` | `NavModel` (one per `NavArrangement`), `SingleScreenModel` (tabs and windows: openers, close, reopen) |
| `core/commons/…/model/navigation/StackModel.kt`, `TabsModel.kt`, `WindowsModel.kt` | The stack, the tabs layout, the windows layout |
| `core/commons/…/model/navigation/NavRequest.kt`, `NavStackEntry.kt` | `NavRequest` (route, kind, origin, background); `NavStackEntry`, `EntryIds` |
| `core/commonsUI/…/ui/navigation/navs/Nav.kt` | `Nav`, the shared `INav` over `NavBackStacks`; `Nav.forEntry` (one screen's `INav`, its requests carry the screen as origin); `LocalNavStackEntry` |
| `core/commonsUI/…/ui/navigation/shell/LayoutChrome.kt` | `rememberLayoutChrome`: what the layout adds around the main screen (tab strip, screen windows) |
| `core/commonsUI/…/ui/navigation/navs/RememberNavs.kt` | `rememberNav()`: saves the back stack across config changes and process death |
| `core/commonsUI/…/ui/navigation/navs/ImeSettler.kt` | Waits for the keyboard to close before every navigation |
| `core/commonsUI/…/ui/navigation/host/NavDestinations.kt` | `NavDestinations` registry, the builders, `NavFamily`, the transitions, `canOpen` |
| `core/commonsUI/…/ui/navigation/host/SharedDestinations.kt` | `NavDestinations.sharedDestinations`: every shared screen |
| `core/commonsUI/…/ui/navigation/host/NavigationHost.kt` | `NavigationHost`: the `NavDisplay` every front end shows |
| `core/commonsUI/…/ui/navigation/routes/RouteNavController.kt` | `isBaseRoute<T>(nav)`, `getRouteWithArguments`, `consumesSharesInPlace` |
| `core/commonsUI/…/ui/app/AmethystApp.kt` | Builds the one `NavDestinations` (shared + `AppRoot.registerDestinations`) that the main pane, the dock's screen columns and the screen windows all draw from |
| `apps/amethyst/src/main/java/com/vitorpamplona/amethyst/ui/navigation/AppNavigation.kt` | Android: `androidDestinations` (Android-only screens), `NavigateIfIntentRequested` |
| `apps/desktopApp/src/jvmMain/kotlin/com/vitorpamplona/amethyst/desktop/app/DesktopAppRoot.kt` | Desktop: `desktopOnlyDestinations`, the web/napplet screens + `unavailable { UnavailableScreen(nav) }` |
| `apps/desktopApp/src/jvmMain/kotlin/com/vitorpamplona/amethyst/desktop/app/DesktopWindowManager.kt` | Desktop: the OS windows (main one hides while screen windows stay), focus, placement, sizes |

## The back stack

`NavBackStacks` holds one `NavModel`, picked by the layout (`NavigationLayoutType.arrangement()`;
the legacy `DECK` value runs as a stack). Every navigation is a `NavRequest` (`Push`, `Drawer`, `Section`,
`Restart`, `Replace`, with an `origin` and a `background` flag) that the model reads its own
way; `canGoBack`, `shown`, `retained` and `windows` tell the host what to draw. The stack layout's
`StackModel` holds two pieces of state:

- `stack`: what is on screen, bottom to top. It is never empty and starts at `Route.Home`.
- `savedTabs`: the root entry of every bottom-bar tab the user left, keyed by its route.

`TabsModel` and `WindowsModel` hold one screen per tab or window, closed rather than popped,
with no back arrow.

Each `NavStackEntry` has a unique `id`. Its `contentKey` (`"nav-$id"`) keys the screen's
`rememberSaveable` state and its ViewModelStore, so the same route opened twice is two
independent screens. The rest is snapshot state, because it can change on an entry already on
screen:

- `route`: `newStack` onto the same destination hands the entry new arguments in place.
- `tabRoute`: the bar route this entry is the root of, if any (`tabRoot` is `tabRoute != null`).
  A tab root has no back arrow, and tab switches fade. Saved tabs are filed under it, so a tab
  re-argued by a deep link is still found by the bar.
- `drawerRoot`: opened from the navigation drawer. It can pop, but it keeps the bottom bar.

Operations (each one in `Nav` runs after `ImeSettler.settle()`):

| `INav` call | `NavRequest` kind | Effect in the stack layout |
|-------------|-----------------|--------|
| `nav(route)` | `Push` | Pushes `route`, unless it is already on top |
| `navDrawer(route)` | `Drawer` | Same push, marked as a drawer screen |
| `newStack(route)` | `Restart` | Drops the latest copy of `route` and everything above it, then shows it once. A same-class top takes the new arguments in place |
| `popUpTo(route, klass)` | `Replace(klass)` | Drops the latest `klass` entry and everything above it, then pushes `route` |
| `navBottomBar(route)` | `Section` | Drops pushes above the current tab root, keeps the left tab root in `savedTabs`, then restores `route`'s saved entry or opens it fresh |
| `popBack()` | `back()` | Pops the top. The last entry is never popped |

`Route.Home` stays at the bottom, so back from any tab returns to Home and back from Home leaves
the app. Nothing above a tab root is saved, so returning to a tab always lands on the tab itself.

## Rendering

`NavigationHost` passes `stack + savedTabs` to `rememberDecoratedNavEntries` with
`rememberSaveableStateHolderNavEntryDecorator()` and `rememberViewModelStoreNavEntryDecorator()`.
Saved tabs therefore keep their state while out of sight. Only `stack` goes to `NavDisplay`. When
an entry leaves both lists, its saved state and ViewModels are cleared.

Each screen draws with its own `INav` (`Nav.forEntry(entry)`; a screen pinned to the dock wraps
it in `ScreenPanelNav`). Its requests carry the screen as their `origin`, `popBack` acts on the screen,
and `canPop()` / `showsBottomBar()` / `titleShownOutside()` ask the model about that entry. So a
leaving screen keeps its arrow during a predictive-back swipe, and one rule decides every back
arrow: a top bar shows it when `nav.canPop()`; never read a composition local for it.
`titleShownOutside()` is true where a tab or a window's title bar already names the screen;
`TopBarWithBackButton` then drops a bar that would hold only that name. Shell chrome outside
any screen reads `Nav` itself, which answers for `LocalNavStackEntry` or the top.

## Dock panel headers

A dock panel shows **one** header: the dock's (`PanelHeader` in `navigation/dock/DockPanelHeader.kt`),
with the panel's name, the dock's ⋮ menu and its put-away button. Content never stacks a top bar
of its own under it. Two ways to get there:

- **Content with no bar** (a feed, the Android assistant's chat): hide the screen's header in the
  panel (`NotificationSidePanel(showHeader = false)`) and put the panel's buttons on the spec:
  `DockPanelSpec.actions`, `titleAccessory`, `onTitleClick` to open the full screen.
- **Content with a bar of its own** (a screen shown both full-screen and in a panel): its bar calls
  `ClaimPanelHeader(title, actions, menu)` (`dock/PanelHeaderSlot.kt`) and draws nothing when that
  returns true: the title takes the panel's name's place, the actions sit before the dock's buttons,
  and the menu rows go on top of the dock's menu (its own rows behind a *Panel layout* row). It
  returns false outside a dock panel and when the slot shows tabs, and the bar then draws itself as
  usual. Claim in the **bar composable**, not in each panel, so every screen using that bar gets it:
  `TopBarWithBackButton` (most screens, so most pinned columns), `ChatTopBar`
  (`features/codingAgentsUI/…/claudecode/ClaudeCodeChatScreen.kt`) and `DevicePanel`'s bar do.
  Pass the overflow menu as `menu` rows (`TopBarWithBackButton(…, menu = { close -> … })`), not as
  a ⋮ `IconButton` in `actions`, or the header gets a second ⋮.
- **One claimant per screen.** Claims stack: the header shows the newest bar and hands it back to
  the one still composed when it leaves, so a pinned screen and the one it opened can overlap. Two
  bars of one screen claiming at once still fight (a screen that wraps a bar which claims, like
  `DevicesScreen` around `DevicePanel`, skips its own bar in a panel: `LocalPanelHeaderSlot.current`).
  `ComposerDialog` clears the slot, so a composer opened from a pinned screen keeps its own bar.

A claimed header's back arrow follows `nav.canPop()` like any other: a panel's `DockPanelNav`
answers false, a pinned screen's `ScreenPanelNav` answers for the panel's own history.
**Known gap:** a pinned screen whose bar is `TopBarExtensibleWithBackButton` or one of its own
(a chat's, a search bar) still draws it under the dock's header; claim there when you touch one.

## Destinations

Register each screen once. Shared screens go in `sharedDestinations`; a platform adds its own
through `AppRoot.registerDestinations` (Android: `androidDestinations`). Content lambdas run in a
`DestinationScope`, whose `nav` is the drawn screen's own `INav`, handed in at render time: the
registration functions take no `nav`, and one table serves every host. The builder decides the
motion (`NavFamily`) and whether the screen is capped to the reading column on wide panes
(`MaybeCappedScreen`):

| Builder | Motion | Cap |
|---------|--------|-----|
| `composableCapped<T> { }` / `composableCappedArgs<T> { route -> }` | fade | capped |
| `composable<T> { }` | fade | full width |
| `composableArgs<T>(capWidth) { route -> }` | fade | capped by default |
| `composableFromEnd<T>(capWidth) { }` / `composableFromEndArgs` | drill-in: slides from the end | capped by default |
| `composableFromBottom<T>(capWidth) { }` / `composableFromBottomArgs` | modal: rises from the bottom | capped by default |

`pushTransition` / `popTransition` in `NavDestinations.kt` read each entry's family and `tabRoot`
flag: a tab root fades, a drill-in slides in from the end and back out to it, a modal rises and
drops, and the screen behind steps back with a slight scale. The predictive-back gesture scrubs
the pop motion. On large screens (`NavTransitionTier.isLargeScreen`) the slides become short
shared-axis nudges.

A route the registry does not know fails the first time it is opened, unless the front end set
`unavailable { }` (the desktop does, since it lacks Health Connect, the QR camera, ...). Use
`canOpen(route)` to hide an entry point to a screen this front end may not have.

## Reading the current route

`nav.currentRoute` reads the top of the snapshot-backed stack. Read it directly, as the rail does
to pick the selected item. Where only a yes/no is needed, wrap it in `derivedStateOf` so the
caller recomposes only when the answer changes:

```kotlin
val onNotifications by remember(nav) { derivedStateOf { nav.currentRoute is Route.Notification } }
```

Outside composition (intent handlers), use `isBaseRoute<Route.X>(nav)` or
`getRouteWithArguments(Route.X::class, nav)`.

## Intents (Android)

`NavigateIfIntentRequested` in `AppNavigation.kt` (called from `AndroidAppRoot`) turns
`ACTION_VIEW`, `ACTION_SEND` / `SEND_MULTIPLE` and NFC intents into `newStack(...)` calls. It
skips the navigation when the screen on top is already that route, and leaves composers that take
re-delivered shares in place (`consumesSharesInPlace`) alone.

## Testing

The back stack is plain state, so tests drive `NavBackStacks` and `Nav` with `runTest`, no
Compose and no mocks: `NavBackStacksTest` and `NavBackStacksLayoutsTest` (commons `commonTest`), and `NavBottomBarStackTest`,
`NavDrawerTest`, `NavImeSettleTest`, `NavDestinationsTest` (commonsUI `commonTest`, package
`com.vitorpamplona.amethyst.commons.ui.navigation`).
