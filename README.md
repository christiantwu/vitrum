# Vitrum

An Android home app in liquid glass: the dock, search, menus, folders and the app drawer are glass
that blurs and refracts the wallpaper, with gesture-driven motion throughout.
Written from scratch in Kotlin and Jetpack Compose. Android 13+. GPL-3.0.

<p align="center"><a href="https://github.com/christiantwu/vitrum/releases/latest"><b>Download the latest APK</b></a></p>

**Status: early.** The home screen is real and editable, hosts widgets, and has an optional feed
page; predictions beyond simple habit ranking are not built yet.

Vitrum shares its source with Aevum, a sibling home app in Material You that is not published
here. Both install side by side, and Vitrum can copy Aevum's setup.

## What works

- **Home screen.** A saved grid of pages (4×7 to start; 3–6 columns by 4–8 rows on the Layout
  tab of Home settings, with an icon-size slider) plus a dock of up to five. Icons sit evenly across
  a page, as far from its edges as from each other, and the dock's sit under the grid's columns.
  Shrinking the grid moves anything that no longer fits to the next free space; nothing is dropped.
  The launcher follows the grid's columns.
  Long-press an icon to lift it; drag to move it, hold it at a side edge to turn the page, drop it on
  the bar at the top to remove it. A new screen appears while dragging and empty screens close up
  afterwards (with two pages side by side, a page empties without closing while the other half of
  its screen is in use). A swipe that starts on something with pages of its own (a large folder)
  turns the home pages as any other swipe does, by its speed, even while the pages are still
  settling from the swipe before; a backstop finishes any page turn ever left resting part-way.
  Back on the home page with nothing open does nothing.
- **Folders.** Drop one app on another to make a folder, or onto a folder to add to it. A folder
  opens out of its icon; its name is editable; dragging its second-to-last app out turns it back
  into a plain icon. "Enlarge" in a folder's menu makes it a 2×2 quick-launch folder, its edges
  where a 2×2 block of icons' edges would be and its name where their labels go: its apps sit
  on a 3×3 grid and open with one tap, more than nine swipe in pages of nine, and a tap between
  them zooms the folder itself open, out of its own spot. "Shrink" turns it back. Either way the
  folder grows or shrinks in place, from the small folder's own plate to the large one's.
- **Widgets.** Long-press empty space and tap "Widgets" (the picker has a search field), or
  pick "Widgets" from an app's icon menu. Tapping a widget in the picker places it in the first spot
  it fits; from there it is lifted, moved and removed like an icon. "Edit widget" in its menu
  reopens the widget's own settings, for widgets that say they can be set up again once placed (the
  same rule as a Pixel's launcher). "Resize" in its menu shows a frame and a faint grid of
  quarter-cell dots: drag an edge handle to size it, or drag inside the frame to move it, both in
  quarter-cell steps. A widget still claims every cell it touches, so nothing can overlap it, and a
  move that is blocked slides along whatever is in the way. Swipes that begin on a widget still turn
  pages and open search and the drawer, unless the widget itself scrolls that way.
- **Adding apps.** Long-press an app in the drawer or in search and drag it onto the home screen.
- **Websites and shortcuts.** A browser's "Add to Home screen" puts a website on the home screen,
  and any other app's shortcut (a contact, a route) arrives the same way. Vitrum asks first, in a
  panel over the app that asked, and adds it only on a tap, in the first free place. It is then an
  icon like an app's: moved, put in the dock or a folder, drawn in the icon theme. Its menu has only
  "Remove from home", since it is not an app to uninstall, and removing it gives it back to Android,
  so adding it again asks again. How it opens is up to the browser that made it, usually in a tab
  of that browser. A shortcut its app has taken back, or lost with its data, leaves the home screen. Shortcuts are on the home screen only, never in the launcher or
  search, nothing from Private Space is added, and a setup copied to Aevum leaves them behind,
  since a shortcut is pinned to the one home app that was asked.
- **Icon menu.** A long press without a drag shows the app's own quick actions first (its
  shortcuts, with their icons; Android only gives these to the default home app), then App info,
  Uninstall and Remove from home. A menu that opens above what was pressed lists them bottom-up,
  so the quick actions are always the entries nearest the finger. Every long-press menu grows out
  of what was pressed and shrinks back into it.
- **Pull-down search.** Drag down anywhere on the home screen. Search grows out of the camera
  cutout, as the iPhone's grows out of its Dynamic Island: a camera-black shape widens into a dark
  pill, drops into place and clears into glass while the icon bed zooms in; closing plays it back
  into the camera. The cutout's real outline comes from the system (`DisplayCutout.getCutoutPath`)
  and is read afresh on every pull, so after folding, unfolding or turning the phone it grows from
  wherever the camera is now, and from the middle of the top edge when the camera is not along the
  top. "Search" on the Glass tab of Home settings swaps that for one panel: the field and the bed
  of suggested apps come down from just above their place together, growing and clearing into
  glass. The search field, the suggestions and the keyboard all track the finger, and a spring
  carries on from its release velocity; pulled past fully open, it stretches with rubber-band
  resistance and settles with a bounce. The keyboard does not bounce with it: once the finger lets
  go it only carries on the way search is going. Behind it the wallpaper stays sharp and in place, darkened
  by about a third, and the home screen's icons and widgets fade out. If Android will not hand the
  keyboard over in time (it sometimes drops the request without saying so), the keyboard is shown
  the ordinary way the moment the finger lifts, never left waiting.
  Search looks through apps, their shortcuts, a set of system settings, sums ("24 * 18", "20% of
  85"; dates and phone numbers are left alone), and phone numbers and web addresses to call or
  open. With the user's permission it also searches contacts (with Call and Text; every match
  ranked by name, word by word and ignoring accents and punctuation, so "jose" finds José and
  "smith john" John Smith; starred ones breaking ties, ahead of contacts Android matched on a
  nickname, email or number), photos and media, all files (documents too; a special access granted
  in Settings), and calendar events, including each repeat of a repeating one. Once, after setup (on
  an install from before this, at the first start after the update), a sheet offers contacts,
  calendar and all files together: Android asks about the first two, then Settings opens for all
  files. "Not now" puts it away for good; it never asks again for something already refused, and is
  not shown if the chips were put away. Under results, chips offer what is still not allowed; a
  cross puts them away, and "Search" on the More tab of Home settings lists every source. Go opens
  the top result; when nothing on the phone matches, it searches the web in the default browser,
  with that browser's own search engine (DuckDuckGo only if the browser takes no searches).
  Contacts, files and events are read on the phone and never leave it.
- **App drawer.** Drag up. The list and the sheet are one gesture: scroll to the top and keep
  pulling to close. Search is a small glass pill at the bottom that is not there until it is wanted:
  it grows out of a dot as the list is scrolled down and shrinks away as it is scrolled back up
  (a list too short to scroll always has it). Tapped, it widens into a full field that rides up on
  the keyboard and filters the list as you type; Go opens the top match. The
  sheet is real glass (refracting edge, lit rim, tint) over a pre-blurred copy of the wallpaper, so
  it never needs a live full-screen blur, and it stops just under the status bar so its edge stays in
  view. It slides over the dock and the home screen, which stay where they are, fade out across the
  swipe, and show through the glass as it rises. That is a picture of the window taken as the pull
  starts: a quarter-size PixelCopy, scaled on the GPU and blurred once, never a live blur. The
  picture is taken ahead of time, half a second after the home screen comes to rest, and moved
  to the GPU then, because reading the screen back makes the render thread wait for the GPU and
  cost the drawer's first frames; one of another page, layout or theme, or over a minute old, is
  not used, and one is taken on the spot instead.
- **Categories.** The launcher lists apps A to Z, or (App drawer on the More tab of Home settings)
  in category folders, as an App Library does: each a glass card showing its first apps, a few
  across (two on a phone, five on an unfolded foldable). Its three large icons open their apps; the
  cluster of small ones in the last corner zooms the card open into a panel of all its apps, A to Z,
  that scrolls, off the panel's bottom edge and fading out under its title
  (the card itself grows into the panel, the same surface throughout, so neither end of the zoom
  shows a seam); a long press on the card, or the dots in the open panel, renames, moves or deletes
  it. Deleting only ungroups the apps; apps in none are in "Other". Long-press an app and choose
  "Add to category" to file it somewhere else, or under a new name. The first time it is turned on,
  Vitrum sorts every app into a starting set (Social, Productivity, Finance, AI, Utilities, Photo &
  video, Entertainment, Music & audio, News & reading, Shopping & food, Travel, Health & fitness,
  Home & devices, Education, Games; one with fewer than two apps is not made). It works that out on
  the phone, asking no server: a built-in list of widely used apps, the category an app declares in
  its own APK (`android:appCategory`; the category Android reports for an installed app also
  carries what its store said, and Google Play files most apps under "productivity"), what the app
  handles (texting, email, maps, the camera, a VPN...), and the words in its name. Apps installed
  later are filed the same way; one the user has moved or unfiled is never moved again. Private
  Space is always listed A to Z and never filed, so nothing Vitrum keeps names what is in it.
- **Left page.** Optional, to the left of the first home page. "Widgets" is a scrolling stack of
  full-width widgets; "Feed" adds the newest stories from sources the user follows, as dark glass
  cards over the frosted wallpaper, one column on a phone and two on a wide screen. Sources are RSS
  or Atom feeds: paste a site and Vitrum finds the feed it advertises. Feeds are fetched straight
  from their publishers, only while the page is open or on a pull to refresh; nothing runs in the
  background. This and setting one of the curated wallpapers are the only things in Vitrum that
  use the network (a web search is handed to the browser).
- **Reading a story.** Tapping a card grows it into a sheet that nearly fills the screen, with the
  article inside it and an "Open original" button. The feed's own copy is used when it carries the
  whole story; otherwise Vitrum fetches the publisher's page once and picks the article out of it
  (jsoup, by where the paragraphs are, as reader modes do), keeping it so it reopens instantly.
  Back (the predictive gesture shrinks it as you swipe), the close button, a tap outside or a pull
  down from the top shrink it back into its card.
- **Wallpapers.** A long press on an empty part of the home screen shrinks the home screen into a
  live preview and raises a glass sheet with a carousel of 50 curated pictures in eight
  collections: space, the night sky, paintings, mountains and ice, water and forest, desert and
  fire, golden hour, and close-ups. All come from Wikimedia Commons under free licences (public
  domain, CC0, CC BY, CC BY-SA, Free Art), so they can ship in a GPL app on F-Droid;
  [WALLPAPERS.md](WALLPAPERS.md) credits each. Vitrum carries only small previews (about 2 MB for
  all 50), and swiping the carousel shows each one in the preview from that alone, under the home
  screen's own icons; once Vitrum has set a wallpaper of its own, the dock and folders refract it
  too. Under each title are its collection, credit and licence; a tap on them opens its Commons
  page. Nothing is downloaded until a picture is chosen: tapping the one in the middle (or its "Set
  wallpaper" button) downloads it from Wikimedia, showing how far it has got, and swiping away gives
  the download up. It is always one of Wikimedia's standard renditions (3840 pixels wide, or 1920
  for smaller originals): original files and unusual sizes are throttled hard. Vitrum then hands it
  to the system, deletes the download and puts the sheet away over the new wallpaper; the next long
  press opens the carousel on it. "Photos" on the sheet sets one of your own photos instead, and the
  Wallpaper tab of Home settings jumps the carousel to the start of a collection. Whatever Vitrum
  sets, from the carousel or your photos, goes on the home screen and the lock screen alike.
- **Liquid glass.** Small panels (dock, search, menus, folders) blur and refract the wallpaper
  live, and large surfaces (the search backdrop, the drawer, the left page) use a copy of the
  wallpaper blurred once, because a live full-screen blur costs tens of milliseconds a frame.
  Glass needs the wallpaper's pixels, which Android will not give a launcher, so Vitrum sets the
  wallpaper itself and keeps a copy. The screen shows the system's own wallpaper, not the copy, so
  nothing shifts when the system animates it; the copy only feeds the glass, and when the wallpaper
  is changed anywhere else (Settings, a gallery app) Vitrum notices and lets the copy go, rather
  than refract a picture that is no longer there. It knows its own picture by Android's number for
  it and, since Android sometimes renumbers the same picture, by the colours Android extracted from
  it, so a renumbering never turns the glass off. "System wallpaper" on the Wallpaper tab of Home
  settings lets it go on purpose, and asks for a second tap first, as glass without it is flat.
  When Vitrum sets a wallpaper it also tells Android which part to use (the middle, in the shape of
  the largest screen held upright), because left to itself Android keeps all of a wide picture and,
  on a foldable, pans the cover screen only within a left-aligned share of it, so the glass (which
  shows the middle) and the home screen would show different parts. The copy is cut the way Android
  cuts the wallpaper: once, centred, to the shape of the device's largest screen, every screen then
  showing the middle of that at its own height. On a foldable that is the inner screen's
  near-square, and the cover screen shows a narrow strip of it, so the picture does not jump on
  folding. Both copies of the wallpaper (sharp and blurred) live on the GPU, since glass draws them
  in many places every frame.
  Folders (small, large, and growing or shrinking between the two) and the launcher's category
  cards are lensed glass drawn in a single pass: a small GPU shader samples the wallpaper exactly
  where it lies behind the plate and bends it near the edges as the rim of a slab of glass would,
  under a tint and a lit rim. The glass search field and its results panel are drawn the same
  way, over the dimmed wallpaper, instead of live-blurring a recording of the whole home scene on
  every frame of the pull: about 1% late frames, down from 9%. An image-filter lens on each of a
  dozen cards re-ran a dozen filters every frame and halved the frame rate; drawn this way a plate
  costs what a picture does, so it can move, scroll and resize every frame (opening a category
  measures 8 ms a frame at the median on a Pixel 10 Pro Fold, as without any lens).
  The "Transparency" slider on the Glass tab of Home settings runs from frosted (tint and blur up to
  roughly double) through the standard look to clear (a fifth of the blur, almost no tint), for
  every glass surface at once. "Glass icons" bakes into each icon a rim of light (one pixel of full
  brightness on the edge, fading to nothing inward, brightest top-left), a faint darker band just
  inside it, and a gloss. The widget picker is the same glass sheet as the launcher, with
  glass-plate cards; lists on both dissolve at the sheet's top edge.
- **Copying setup from Aevum.** With Aevum installed, Vitrum offers
  once on its first run to copy its setup: the home screen and dock, folders, categories, feeds,
  settings and app usage, and the wallpaper when Aevum set the one showing now (it is taken as it
  is, never set again). The More tab of Home settings offers it again whenever Aevum has a setup,
  and Aevum can copy Vitrum's the same way. Widgets belong to the app that hosts them, so they
  arrive as placeholders in their place ("Widget not copied") to add again, except ones already
  bound in the same place, so copying a setup back where it came from loses none; the sheet says how
  many widgets a copy would remove. Permissions and the choice of home app are each app's own: after
  a first-run copy the app copied into offers search's permissions itself, in its one-time sheet; a
  copy made later from Home settings asks for nothing, and what is still not allowed stays under
  "Search" in Home settings. Each app serves its setup through `share/SetupProvider.kt`, which
  answers only the other app, signed with the same key or, as the author publishes them, with one of
  the author's keys (`share/SetupTrust.kt`).
- **Icon theme:** Off, Grayscale or Wallpaper, for every icon the launcher draws (home screen,
  dock, folders, the launcher, search, categories, the icon being dragged, the icons of an app's
  shortcuts in its menu, and the app icon the widget picker shows for a widget with no preview),
  chosen on the Glass tab of Home settings. Off leaves each icon as its app drew it. Grayscale is
  the app's own artwork with the colour taken out. Wallpaper is a single-colour glyph on an opaque
  plate, in the colours Android derives from the wallpaper (its own palette, the one "Wallpaper &
  style" shows, not colours sampled from the picture): Android's own dark pair for themed icons.
  Android derives them only once a wallpaper is set, so the studio's preview of one not yet set
  still shows the icons in the current colours. The glyph is the app's own monochrome icon where it
  ships a usable one; for the many apps that do not, one is made from the artwork, as Android does
  for its own themed icons, and where even that fails the artwork is drawn in the plate's two
  colours, so no icon is left in its own. "Glass icons" draws its rim over whichever theme is
  chosen. Widget previews and live widgets, contact photos, feed pictures, wallpaper thumbnails and
  the Work and Private Space badge keep their colours. It starts at Off, and setup copy carries it
  both ways.
- **Icon shapes.** Icons are rendered under Vitrum's own mask.
- **Return-to-icon.** Vitrum answers the system launcher's gesture-navigation contract, so swiping
  home shrinks the app into its icon, or into the folder that holds it.
- **Profiles.** Every app is identified by component and profile. Work and Private Space apps are
  listed in their own drawer sections; Private Space apps cannot be placed on the home screen.
- **Large screens.** One layout for every screen: a window 600dp or wider shows two pages side by
  side. Folding and rotating do not restart the activity.

Long-press an empty part of the home screen and it shrinks into a live preview above a glass sheet:
the wallpaper carousel, then "Photos", "Widgets" and "Settings". "Settings" grows the same sheet
into Home settings, in four tabs: Wallpaper (the collections, your own photos, the system's
wallpaper), Layout (the grid, icon size and shape, the left page), Glass (glass icons,
transparency and the icon theme) and More (how the launcher is arranged, what search looks
through, the copy from Aevum, and the home app). The preview shows each change as it is made. Back
leaves Home settings, then puts the sheet away; a tap above the sheet, a pull down or Home puts it
away at once.

## How it is built

Glass redoes its blur and refraction whenever what it looks through changes, and the home scene
changes on every frame of a page swipe or feed scroll; the GPU redoes it even for glass that is
hidden. So glass over the wallpaper alone (the dock) looks at the wallpaper alone, and glass that is
not on screen (the closed search) is not glass at all until it is needed. Measure on a phone with
`dumpsys gfxinfo` and `atrace`; the emulator does not show this.

One rule is easy to break and fatal: a glass panel must never be drawn inside the layer that glass
refracts, or the renderer recurses into itself and the process dies. Menus and sheets are therefore
drawn at the root, outside that layer.

Every surface draws from a "skin" (`ui/Theme.kt`): composables ask for a role, such as a card or
text on a surface, and never name a colour.

The code is laid out for the tree Vitrum shares with Aevum. Shared code is in `app/src/main` (its
Kotlin package is `io.github.christiantwu.aevum`). The liquid glass design is the Gradle product
flavor `glass`, in `app/src/glass`: declarations (`ui/Design*.kt`, `share/DesignSetup.kt`,
`icons/DesignIcons.kt`) that shared code calls without knowing which design it gets, plus
`ui/GlassLens.kt` and the kyant backdrop library. Nothing in `src/main` may branch on the design.

The rules of the home screen (what a drop does, how folders and pages tidy themselves) live in
`data/HomeLayout.kt`, the launcher's categories in `data/Categories.kt`, and feed parsing in
`data/FeedParser.kt`; all three are plain Kotlin with no Android in them and have their own tests.
To check the parser against real feeds, download some into a folder and run the tests with
`AEVUM_FEED_SAMPLES` pointing at it.

## Install

Download `vitrum-<version>.apk` from the [latest release](https://github.com/christiantwu/vitrum/releases/latest) and open it on the phone
(Android 13 or newer). Its signing certificate's SHA-256 is
`D7:1C:2D:FD:43:5C:5B:D8:83:CF:4E:A1:60:78:A3:14:4F:8E:F1:60:75:E4:88:CA:CE:EF:C3:71:16:CA:80:95`.
Then long-press the home screen, tap "Settings", open the More tab and choose "Set as home app".

## Build

Needs JDK 17 or newer and the Android SDK (`local.properties` with `sdk.dir`, or `ANDROID_HOME`).

```sh
./gradlew test             # unit tests
./gradlew assembleRelease
adb install -r app/build/outputs/apk/glass/release/app-glass-release.apk
```

Vitrum is `io.github.christiantwu.vitrum`. A build of your own is signed with your machine's debug
key, unless a `keystore.properties` beside `settings.gradle.kts` names a key (`storeFile`,
`storePassword`, `keyAlias`, `keyPassword`). An app updates in place only with the key it was
installed with, so your build cannot update a published install, or the reverse. Never uninstall
the app to get past a signature error, since its home screen and settings go with it.

Judge performance on the release build only. Debug builds of Compose apps run several times slower:
on a Pixel 10 Pro Fold the same drawer scroll missed about 20% of frame deadlines as a debug build
and under 1% as a release build.

## Contributing

Issues and pull requests are welcome. Vitrum is developed in the tree it shares with Aevum, so an
accepted change is applied there and arrives here with the next update, rather than being merged
directly.

## Decisions so far

- From scratch rather than a Launcher3/Lawnchair fork: motion and glass live in the rendering layer,
  and without root a fork brings no better integration with Recents.
- The system notification shade, not a custom one.
- The feed page uses RSS and Atom sources only; nothing that needs an account.
- Liquid glass is a design of its own, not a theme of another launcher: Vitrum and Aevum are
  separate apps, and there is no theme switch inside either.
- Widgets use the standard grid; fine sub-grid positioning is shelved, but stored positions
  should not rule it out.
- No Google Play Services, so the app can ship on F-Droid.

## Platform limits

- On GrapheneOS, network access is a per-app switch, and an app that gains it in an update starts
  with it off. The feed page and the wallpaper sheet detect this and offer to turn it on.
- App open and close animations and Recents belong to the system launcher. A third-party home app
  gets a scale-up from the icon on open and the icon-position contract on close, nothing more.
- On large screens the taskbar is drawn by the system launcher and is not Vitrum's to control.

## Licence

GPL-3.0; see [LICENSE](LICENSE). Libraries: [Backdrop](https://github.com/Kyant0/AndroidLiquidGlass)
by Kyant (Apache-2.0) for liquid glass, [jsoup](https://jsoup.org) (MIT), Coil and AndroidX
(Apache-2.0). The wallpapers keep their own licences, listed in [WALLPAPERS.md](WALLPAPERS.md).
