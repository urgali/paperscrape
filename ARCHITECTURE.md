# ARCHITECTURE.md

Technical description of PaperScrape as it exists today. This document
describes the **current** implementation, including its known weaknesses.
Planned work and visual design decisions are deliberately **not** in here: this file is limited to the
implementation as it stands.

It is kept by hand: where this text and the source disagree, the source is right.

---

## 1. Project structure

Single-module Gradle project.

```
PaperScrape/
├── app/
│   ├── build.gradle.kts
│   ├── proguard-rules.pro
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── kotlin/com/paperscrape/livewallpaper/
│       │   ├── Bounded.kt       the bounded read for downloaded text and imported documents
│       │   ├── engine/          rendering, scene model, themes, effects
│       │   ├── icon/            the seasonal launcher icon
│       │   ├── prefs/           DataStore persistence
│       │   ├── location/        optional location: GPS, network/cell, or custom
│       │   ├── weather/         optional live weather
│       │   ├── update/          in-app update check
│       │   └── ui/              Compose settings screen
│       └── res/
│           ├── drawable/        vector launcher icons + wallpaper thumbnail
│           ├── drawable-nodpi/  sprite PNGs
│           ├── mipmap-anydpi/   adaptive launcher icons, one per launcher alias
│           ├── values/          strings, colors, themes
│           └── xml/             wallpaper, backup rules, update file paths
├── tools/assets/                offline asset source pipeline (not part of the build)
├── .github/workflows/           CI
├── gradle/wrapper/
├── release-notes/               one file per release tag
├── scripts/                     release keystore helper
└── debug.keystore               deliberately committed: it signs the debug and perf builds
```

### Size

**No counts are written here**: the tree answers them.

```bash
find app/src/main -name '*.kt' | wc -l                              # Kotlin files, main
find app/src/main -name '*.kt' -print0 | xargs -0 cat | wc -l       # Kotlin lines, main
ls app/src/main/res/drawable-nodpi/*.png | wc -l                    # shipped sprites
ls app/src/main/res/drawable/*.xml | wc -l                          # vector drawables
grep -rc '@Test' app/src/test --include='*.kt'       | awk -F: '{n+=$2} END{print n}'   # unit
grep -rc '@Test' app/src/androidTest --include='*.kt' | awk -F: '{n+=$2} END{print n}'  # instrumented
find app/src/main -name '*.kt' -print0 | xargs -0 wc -l | sort -rn | sed -n '2,6p'      # largest files
```

The one thing that is a property rather than a count: **the shipped sprite set contains no
pixel-identical pair** -- the same pixels, however compressed (`validate` and `SpriteVariantTest` both fail on one).

---

## 2. Main components

### `engine/`

| File | Responsibility |
|---|---|
| `PaperWallpaperService.kt` | `WallpaperService` + inner `PaperEngine`. Owns the render thread, the `Canvas` fallback loop, surface lifecycle, preference collection, location and weather refresh. Holds the Live Weather loop: a two-minute check tick that only fetches once an hour, unless an input in `LiveWeatherInputs` changed, the location moved to another place (a written place more than `LiveWeatherSchedule.WRITTEN_PLACE_KM`, 10 m; the phone's position farther than `LiveWeatherSchedule.SAME_PLACE_KM`, 3 km, read on every pass with no request by `DeviceLocationProvider.heldFix` and taken by `LiveWeatherSchedule.takesHeldPosition`), or the wallpaper came back on screen with the last success an hour old (`ShowingRefresh`, decision 99: at once, then 5, 10 and 20 seconds after a request that found no network); before it searches for the phone's position a showing takes the answer the hidden hour's job kept (`takeWeather`, `WeatherRepository.kept`); the tick comes sooner when a try for the phone's position or a quick retry falls due (`SolarDaySchedule.nextPassDelayMillis`, `LiveWeatherSchedule.passDelayMillis`). Every pass is caught whole: an exception is logged and the next pass runs. A change of those inputs or of the location source drops the forecast from the scene at once (`forgetPublishedWeatherStatus`, on the main thread, the renderer told through `applyLiveWeather` on the render thread), and a pass whose request was in flight keeps and draws nothing of it. Of two engines at once, the status the settings read is written by the one last on screen (`WeatherStatusWriter`, `LiveWeatherStatusWriter`). The engine asks the phone for its position through the process's `LocationRequestLock`, and its settings collector starts one search per choice of source (`SearchPerChoice`; `DeviceSourceChoice`, the choice waiting for its search, is the process's, so a second engine makes none for it). **The settings page's ask** is the stored `refresh_asked_at` (`WallpaperSettings.refreshAskedAtMillis`), written with the position *Update location now* found (`WallpaperPrefs.setDevicePositionFoundNow`, one edit) and by *Update weather now* under a Custom place (`askRefreshNow`): the engine reads only that it **changed** -- takes the saved position at once (sunrise and sunset), forgets the last request's place and time and wakes the loop, so the weather is asked at the next pass on screen whatever the distance (decision 111); an engine's first settings ask nothing. The engine counts its showings (`showings`) where on screen changes. It also records, once, that the home screen has moved the wallpaper with a swipe (`SwipeReport`, `onOffsetsChanged`), which *Swipe scroll* waits for. |
| `WallpaperEngineCensus.kt` | Whether this process is drawing the phone's wallpaper: its engines that are not a picker's preview, counted. The settings screen's top button reads it to say "PaperScrape is your wallpaper". Counted from the engines rather than asked of `WallpaperManager.getWallpaperInfo()`, which names PaperScrape as soon as the system has opened a connection, engine or not (after a force-stop, over a blank home screen). |
| `PaperRenderer.kt` | Draws sky, stars, the shooting stars, sun/moon, clouds, precipitation, rainbow, mountains (each followed at once by the distant houses standing on it), hills, lake and its decorations, birds, falling leaves. Owns scroll/parallax state and the depth mapping constants. Makes the scene's `SceneObjectRenderer` for each theme with `streetDrawnByStretches` and an `EndlessStreet` (`attachEndless`), and retires that street when the engine is destroyed (`retireStreet`). **The shooting stars** (decision 114) are `ShootingStars` in `StarField.kt`, pure functions of the scene clock, so a frame shows the same star whenever it is drawn: one in each `PERIOD_SECONDS` (180 s), its start dealt from the period's index (`startSeconds`), three in ten followed `SECOND_DELAY` (0.45 s) later by a second (`PAIR_SHARE`), each of its own length, heading and speed (`progress`, `leftward`, `startX`, `startY`), its brightness times the stars' own visibility, none by day (`fade`) -- drawn while `shootingStarsDrawn` (*Show Stars* on with a star in the field and *Shooting stars* on) as a head and a trail of 36 atlas discs, after the stars and the moon and before the clouds. |
| `SceneObjectRenderer.kt` | Draws ground-anchored scene objects (houses, towers, shops, trees, parasols, seasonal decorations), the road, cars and people. A tower whose foot stands on the hill's crest is drawn a little forward (`EndlessHills.towerDrawnDepth`, the drawn depth only, never farther than `SceneSpace.towerDrawnMinDepth` of its size variation: 0.02 for every tower the built-ins make, farther forward for a random theme's smaller towers, decision 152), and the order is sorted by that drawn depth once per layout, never per frame. Each place among the houses (five on a built-in street) draws the building the dice gives that copy of it (`BuildingDice`, by the copy's own number -- `SceneObjectRenderer.copyOf`: the place's representative copy plus `tileIndex`, the scroll's whole tiles, `scrollTileBias` taken out -- and the theme's seed, allocation-free), each of the seven with a runtime of its own -- roster, windows, doorway, kept across rebuilds and advanced every frame on its group's hours -- and no place is drawn smaller than `placeScaleFloor`; each house and tower draws the shape the dice gives it, one runtime a shape of its family (`StaticRuntime.alternatives`, given by `giveAlternatives`, each with its roster and a tower's doorway; the runtime they belong to, never drawn itself, holds none), and a rebuilt list hands each alternative's doorway to the same silhouette's (`rebuildStaticRuntimes`, decision 154). The scene's renderer, made with `streetDrawnByStretches` (decision 143), builds no street of its own -- no places, masks, storefronts, rosters or near row -- and draws the road, the people and the cars, lending its dice to the stretches. Nothing about the street changes when the engine becomes visible again: a building changes only when it comes in from the edge. A shut building draws its blinds and its door's shutter (`drawShut`, `DoorShutter`); with *Lights on the buildings* on every building draws its decorations -- the roof string, the wreath, a tower's star, where the table says, through `ChristmasDecorations`, the sequence the gallery card draws them from too (`drawDecorations`) -- and with *Christmas firs* on one tree in three is the fir A (`drawFir`, `FirTable`); bulbs are discs (`SpriteBlitter.drawDisc`), wreaths blits of the atlas. |
| `Storefronts.kt` | The seven buildings among the houses: `Storefront` -- the restaurant, the bar and the shop (`StorefrontGroup.SHOPS`), the school, the fire station, the police station and the hospital (`PUBLIC`) -- each with its group, the people at its windows and the place its identity is taken from (`home`); and `StorefrontStreet`, the places, the identities and the gallery card's street: decks of the seven dealt along the street's places in order, each a head of three -- the street's anchor, one of the seven drawn by the theme's seed and the same in every deck, and two others -- and a tail of the other four, shuffled by the theme's seed (one street a theme), the seam between two decks cleared by order alone from the deck's own shuffle and its two neighbours': never the same building in four places in a row and all seven in every deck. The wallpaper's places are the dice's (`BuildingDice.kt`). The identities the seven take their people, colour and figure from (`identities`: on a built-in street fixed ones, a literal, and on a saved built-in theme whose places are today's, recognised by them, the same -- `builtInStreetOf`; on another saved street the places where the theme stores them, `SceneObjectLayout.placesAsSaved`), worn as each stretch wears them (`ofStretch`, decision 143: each moved along the tile by the stretch's street salt, its figure and depth kept); the gallery card's three, one place a row of the size table (`firstStretch`, `cardPlaceOf`). |
| `BuildingDice.kt` | The dice for the houses' shapes, the seven buildings in the places and the towers' crowns (decision 60): a roll when a copy comes in at the draw loop's extent, never a value on the screen in its population (the street's and the near row's slots together), the least shown and the farthest where the catalogue is short; at a frame's end a copy off the screen that repeats one on it rolls again. Plain arrays sized once, the slots drawn this frame and the last in two lists; nothing allocated in a frame. On the endless street a stretch scrolled back keeps its roll (`keepOnReturn`, decision 145) while no other stretch of its place in the ring has been drawn (`EndlessStreet.kt`). A building's slot is its number among its row's buildings alone (`SceneObjectRenderer.diceNumbers`), whatever else the row has or leaves out. `keep` and `take` hand its values to and from `SceneStreets`. |
| `SpriteBlitter.kt` | The single sprite-blitting path, shared by both renderers, plus the `SpriteScale` convention selector and the one definition of `SPRITE_PIXELS_PER_UNIT`. |
| `SceneCanvas.kt` | The drawing interface both renderers target, plus `SceneShape`, the closed polygon drawn in place of `Path`. |
| `CanvasSceneTarget.kt` | `SceneCanvas` over `android.graphics.Canvas`: the settings preview and the EGL fallback. Owns a `GradientShaderCache`, so its three gradient entry points reuse shaders instead of building one per call. |
| `GlSceneTarget.kt` | `SceneCanvas` over OpenGL ES 2.0: transform stack, tessellation, batching. |
| `GlSpriteProgram.kt` | The one shader program; sprites and flat fills share it. |
| `GlTextureCache.kt` | Drawable resource id → texture handle, UV rectangle and pixel size. Routes each sprite to the atlas or to a texture of its own. A blit finds its entry through `SpriteEntryIndex`. |
| `GlTextureAtlas.kt` | The shared atlas texture and its uploads. |
| `AtlasPacker.kt` | Where each entry sits in the atlas, as pure testable arithmetic: a skyline packer. |
| `GlRenderThread.kt` | EGL context and surface lifecycle, the render loop, and the cross-thread event queue. |
| `SceneTransform.kt` | The `save`/`restore`/`translate`/`scale`/`rotate` arithmetic, as pure testable code. |
| `SceneObject.kt` | Scene object data model (`StaticSceneObject`, `CarObject`, `SceneObjectLayout`) and `SceneObjectCatalog`, which generates candidate slots per category. Of a street's ten building candidates the six of the shop band are places among the houses but one, which stays the tower it was (`buildingCandidates`: five places and five tower candidates, the towers' crowns dealt over seven tower slots, so each tower keeps the crown it had when the street had seven). The twelve built-in themes' own streets (what a saved built-in theme is recognised by) plan their five places together (`planStreets`): one in each fifth of the tile, each for the widest and the tallest of the six buildings that may stand in it, declared and on ink (`frontRects`: the 40 % rule and the trunks measured on every one of the six fronts, with both species of tree and each house as tall as it draws), never five on one screen, no spot under more than four themes' places of one row; a tree or a parasol in a place's way moves, keeping its density, its colour, its autumn tone and its kind (`relocated`). The plan is not computed when the app starts: `ShopPlanTable.kt` holds its answer. A saved street keeps its places, and on every load a place in which one of the six would be crossed or covered past the rule moves as little as it takes (`placesClearedOnSavedStreet`, called by `sceneObjectLayoutFromJson` in `CustomThemeData.kt`), and the layout remembers where the theme stored it (`SceneObjectLayout.placesAsSaved`): the six buildings take their identity from there and a save writes it back there; random themes are not planned. |
| `SceneTheme.kt` | Theme data model and built-in theme catalog. |
| `SceneCustomization.kt` | Per-category visibility/density/colour configuration plus sky, stars, clouds, precipitation, rainbow, mountains, distant houses, lake, birds config. The shops have a colour pair of their own, `shops`, beside the towers' `buildings`, and the public buildings theirs, `publics`, with opening hours of their own (`publicHoursEnabled`, `publicOpenHour`, `publicCloseHour`); a house or a tower wears the pair `buildingColoursFor` gives its variant, a building among the houses its group's (`storefrontColours`, `storefrontWall`), and each built-in theme starts its towers, shops and public buildings from colours of its own (`builtInTowerColours`, `builtInShopColours`, `builtInPublicColours`). The Christmas decorations are three switches (`christmasBuildingLightsEnabled`, stored under the key of the single *Christmas lights* switch they replaced, `christmasTreeLightsEnabled`, `christmasFirsEnabled`, the other two read from that key where a payload has none of their own), Halloween has six more beside `halloweenEnabled` (`laughingMoonEnabled`, `nightSkyByDayEnabled`, `halloweenDecorationsEnabled`, `bloodRainEnabled`, `headlessHorsemanEnabled` and `stillMoonEnabled`, in force by `stillMoonActive()`) and the scarecrows a config of their own, `scarecrows` (visibility and density, their candidates the snowmen's places, `SceneObjectType.SCARECROW`, kept by a coin of their own and never written into a saved layout); `DecorationExclusion` is the one statement of "the Halloween decorations and the Christmas ones are never on together", read by the settings, the setters and every reader of stored data; a switch counts there only while it has something to hang on (`treesStand`; `firsCanStand`, false on a street of palms alone with *Palms* on, where no fir grows; `halloweenDecorationsHang` and `buildingLightsHang`, with `placesStand` and `shopsStand`: *Show Shops* and *Show Public buildings* carry their buildings only on a street with places among the houses, and the Halloween decorations hang on the shops alone of the six), the same tests the settings grey a switch by. The reading of stored data (`resolved`) counts the buildings' switches as the shops and the public buildings on every street, as the gallery card draws them on any, so what is drawn does not depend on the street's places. **A value the class's defaults read lives in its companion, before `DEFAULT`** (`SCARECROWS_OFF`): a top-level value of the file read by the defaults makes a cycle with the file's values that read `DEFAULT`, and crashes the engine when it touches the class first (`FirstClassTouchedTest`). The switches `fireworksEnabled` (decision 103), `keepRoad` (104), and `shopsVisible` and `publicsVisible`, the six buildings among the houses (109; `placesVisible`, either of them); `offWhereBornWithout` and `readAsDrawnBefore` read a random street's and an older store's settings. Every reader keeps a customization within its controls (`keptWithinItsControls`, decision 162; §4, "Backup and theme-share formats"), with the limits the sliders read (`AMOUNT_MIN`..`AMOUNT_MAX`, `OPENING_HOUR_MIN`..`OPENING_HOUR_MAX`, `quantiseToQuarterHour`), the colour the picker and the *Hex* field write (`opaqueAsThePickerWrites`) and the birds' `BIRD_COLOUR_COUNT` colours, as many as the factory customization and every built-in theme start with (`BirdColourCountTest`). |
| `LiveWeatherSceneRules.kt` | Which layer's settings win while Live Weather is active — clouds, the lightning flash, and whether the rainbow shows (`rainbowUnderForecast`: not under the forecast's rain, snow or thunderstorm). Pure, because the defect it prevents is not a wrong value in any one layer but the layers disagreeing: rain from an empty sky, or a flash over a dry scene. Three layers, one rule. |
| `StormAtmosphere.kt` | How much the weather darkens the scene, and what that darkening does to a colour. One pure `strength(...) -> 0..1` feeds sky darkening, cloud darkening and sun attenuation, so the three cannot disagree about how bad the weather is. `dim` pulls a colour toward its own Rec. 601 luminance and then down, which keeps the blend relative to the theme's palette rather than substituting a storm one. Applied *on top of* the day/night colour, so the two are orthogonal and combine. |
| `SunArc.kt` | How high the sun's and the moon's arc rises for a *Sun/Cloud Height* on a given screen: the slider spread up to where the sun and its ring stay under the status bar. The sun, the moon, the still moon and the clouds read it. |
| `CloudBand.kt` | Where the cloud band sits and what hangs off it: the clouds, the rain's fall origin, and the lightning's origin. Pure, and separate, so all three are derived from one function and cannot drift apart: a copy of the arithmetic at each call site would let the bolts be born above the band instead of inside it. |
| `CustomThemeData.kt` | JSON (de)serialisation of custom themes and overrides; a saved theme's `randomSourceId`, the random theme whose stretches it shows (decision 150); every customization read within its controls (`sceneCustomizationFromJson`, `keptWithinItsControls`, decision 162). |
| `CustomThemeRegistry.kt` | Synchronous in-memory cache of custom themes, with a `generation()` counter used to detect changes; `randomSourceFor`, the random theme whose stretches a saved theme shows (`EndlessStreets.layoutFor`, decision 150). |
| `RandomSceneGenerator.kt` | Procedural theme/layout generation for the "Random" theme. A random layout stands at most four places among the houses in a tile (`atMostFourPlaces`), the most the street's rule of four keeps apart on one screen. |
| `SeasonalThemeRules.kt` | Date-based automatic theme selection (includes a Computus implementation for Easter). Reads its dates from `SeasonalCalendar` rather than holding them. |
| `SeasonalCalendar.kt` | The calendar as data: the eight `CalendarWindow`s, their factory spans, and the user's edits to them. Stores **only the difference** from the factory, so an untouched install has no document at all. |
| `SeasonalCalendarCoverage.kt` | Walks the year to find gaps and same-tier overlaps. One enumeration, shared by the settings screen's gate and by the tests; `refusedBySettings`, a calendar the page would refuse, which the store and a backup do not keep (decision 162). |
| `SunPositionCalculator.kt` | Day phase, sun/moon arc position, moon phase, simplified sunrise/sunset. |
| `FireworkEffect.kt`, `FireworkDrawer.kt` | The fireworks (decision 118), at night under the theme's switch. `FireworkEffect` is the show's program and its bursts: single bursts 3.5 to 7.5 s apart, a salvo of three after every five, a finale of seven every 180 s of fireworks (the first at 40 s), each burst with its rocket a second before it, one of four styles dealt never the same twice in a row (paper flower, flying paper, sparks, sparks with light), one of five kinds and its colours from six paper colours; the show's clock runs only while the fireworks are on. Every burst and piece lives in fixed arrays (12 bursts of at most 64 pieces, 24 pending launches), so nothing is allocated after construction. `FireworkDrawer` draws what the effect holds with two kinds of mark -- discs of the atlas (`SpriteBlitter.drawDisc`) and four-point convex shapes (`SceneCanvas.drawShape`) for the rockets, pieces, streaks and petals -- and, for the sparks with light, two radial glows (`SceneCanvas.drawFadingGlow`), all in the frame's one batch on the GPU; no sprite of its own. The gallery card's three flowers are built by the same `petalCorners`. |
| `SantaSleighEffect.kt` | Santa's sleigh as a self-contained timed effect. |
| `SceneRandom.kt` | `SceneRandom.source`, the one random source of the sky's visitors -- the sleigh and its gifts, the fireworks, the Headless Horseman: `Random.Default` in the app, a seeded `Random` in a test that draws the same frames twice. `FireworkEffect` reads it at every update. |
| `GroundSnow.kt` | The snow's colour under the winter palette (decision 117), as pure arithmetic over `SceneColour`: the snow's day/night pair (the theme's own hills when its day ground is snow -- `encodedLuminance` 200 or more and channels within 24 -- else Winter's `#E9F1F7`/`#27364A`), the hills drawn in it (`hillsDay`, `hillsNight`), the frame's colour of the lying snow and the front mountains (`snowAt`: the pair on the day blend, a quarter of the way to white), the back mountains 12 % darker (`backMountains`). The lying-snow sprites stay fixed art and are multiplied by `snowAt`, asked once a frame by `PaperRenderer` and `SceneObjectRenderer` and once by the gallery card. **Computed, nothing stored**: the store, the backup, the theme files and the saved themes keep the user's hills and mountains colours, drawn again with the palette off; the settings show the snow read-only (`SettingsUiModel.winterLandscape`). |
| `HeadlessHorsemanEffect.kt`, `HeadlessHorsemanDrawer.kt`, `HorsemanTable.kt` | The Headless Horseman, on the sleigh's pattern: `HorsemanFlight` (pure, JVM-tested) is the flight -- the sleigh's rhythm, the crossing, the fade; handed each frame how soon the sleigh flies (`SantaSleighEffect.secondsToFlight`, infinite with *Santa* off), it sets off only with the sky its own for the whole crossing, so the two are never in the sky together -- but for *Santa* turned on while he flies -- and his throw: the arm's angle for each pumpkin (wound back, swung forward, let go, back: `armDegrees`), the pumpkin in his hand gone and growing again (`handPumpkinScale`), and the pumpkin thrown from where his hand lets it go (`handX`/`handY`, from the seat as last drawn) with the group's speed and a push, up a few pixels and down to the pavement, from a **fixed pool** of primitive arrays, a slot taken and given back, so a frame that throws one allocates nothing; the effect hands the group to the drawer, then draws the pumpkins in the air in front of it -- their flames itself, the pumpkin through the drawer --; the drawer lays its pieces (the cape swinging about the shoulders, the legs, the horse in four poses, the reins, the rider's body, his near arm turned about the shoulder with the pumpkin in its hand) at `HeadlessHorsemanScale.pxPerUnit` -- the rider as tall against a pedestrian as Santa -- from `HorsemanTable`, written by `tools/assets/horseman/build_horseman.py`. |
| `SantaSleighDrawer.kt`, `SantaSleighTable.kt` | Santa's sleigh group: the drawer lays its pieces -- the sleigh, two reindeer in four poses, the cords, Rudolph's nose -- at `SantaSleighScale.pxPerUnit`, in the order that keeps every detail whole: the traces behind everything, then the sleigh, the reins from the top of Santa's fist to the front of each collar, the reindeer over them, Rudolph's nose; the table, generated by `tools/assets/sleigh/build_sleigh.py`, is where each piece and each cord's end stands. |
| `SceneSpace.kt` | **The one place the world's size is stated.** The horizon, the ground plane's projection, the road's lanes and edges, and every category's real height in metres against the local units its art occupies. Every base scale is derived here, so the ratios between objects cannot be edited one at a time. The hills' crest's waves too (`hillCrestWave`: three sines of 2, 3 and 5 waves a stretch, decision 139), which `EndlessHills` blends across each stretch and draws the hills, plants the towers and stands the parasols by. |
| `SceneState.kt` | The scene's seed and position (decision 148): read once from the app's own file (`files/scene_state.txt`, never the backup nor a theme's file) when the first renderer is built, a new seed (`SecureRandom`, never 0) and position 0 when there is none or it does not read; handed every 30 s of the scene's time, when the wallpaper is hidden, when the theme changes, when a new *Parallax strength* rescales the position and by the render thread's last act when its engine ends, to a thread of its own (`PaperScrapeSceneState`), which writes the file only when its text would change: the seed or the position (its bits: `-0.0` is not `0.0`) differs from what it last wrote, or from what it read where the file held exactly the text it writes (a file that reads the same in other words is written once); a scene at *Scroll speed* 0 leaves it as it is; a write or a rename that fails is not counted, and the next save writes. `shownStretch` is the stretch under the screen's middle, which the gallery card draws (decision 149). The system picker's preview reads all of it and writes none (`PaperRenderer.keepsScene`). |
| `SceneStreets.kt` | The buildings of the streets, kept beside the scene's place (decision 169): what the dice of each of the last 16 themes drawn holds (`BuildingDice.keep`: slot, stretch, population, value), handed over by the drawing thread with the place (`PaperRenderer.keepScene`, nothing allocated) and when the theme changes, given to a new street's dice (`BuildingDice.take`). In a file of the app's own (`files/scene_streets.txt`), read once a process, written by `SceneState`'s thread only when a building has changed; one that begins with another scene's seed, or a line that does not read, gives nothing and the dice rolls. |
| `SceneSalt.kt` | The salts of the scene (decision 143): the sky's and the far's from the scene's seed (`skySalt`), and each stretch's, a layer each -- the street, the near row, the hills, the two rows of mountains, the ground -- from the seed and the stretch's number (`stretchSalt`). |
| `SceneTime.kt` | Scene time as a `@JvmInline value class` over `Double`, with every read bounded at the point of use. A `Float` accumulator would stop advancing after ~12 days of visible uptime. |
| `SwipeReport.kt` | Whether the home screen has moved the wallpaper with a swipe: the offset moving between pages (a step above 0) away from the first one an engine that is not a preview received. *Swipe scroll* reads on only after that (`WallpaperSettings.swipeReported`); many home screens never report a swipe, the BV6600's among them. Pure, JVM-tested. |
| `SolarDaySchedule.kt` | When the wallpaper's loop works the sunrise and sunset out again (`onTick`): a stale day -- another day or another UTC offset than the times were worked out for -- recomputed from a Custom position, and asked of the phone for a position from it; the phone asked for its position when a weather refresh that would be sent is due (`LiveWeatherSchedule.wouldFetch`), while no position from it is held, and when a try after a search that found nothing is due, held position or not; a phone position forgotten the moment the phone stops allowing it; nothing asked at a fixed hour, where the scene draws the default 6:00 and 20:00 (`sceneDay`); and the scene's hour, read on the UTC offset the times held were worked out for (`sceneHour`), so the hour and the two times move together across a change of the clocks. Pure, JVM-tested. |
| `SolarDay.kt` | Today's sunrise, sunset and whether they came from a real position, as one immutable value. Published through a single `@Volatile` reference on the engine so the render thread cannot read a sunrise from one location beside a sunset from another — which three separate fields, `@Volatile` or not, allow. |
| `LakeLanes.kt` | Which lane each lake decoration occupies and how deep it sits, so boats cannot share a line and a leaping dolphin sorts by where its body is rather than by the lane it left. The waves sort in the same pass, and every kind is keyed by where its own drawing meets the water (`visibleWaterline`). |
| `WaveTint.kt` | Where a wave's body and foam sit in luma, given the water under them. Pure arithmetic, so `WaveContrastTest` measures the same numbers the renderer draws: both papers lighter than the water (the body at least `LIGHTER_BODY_MIN_GAP` 30 above it, the foam at least `FOAM_OVER_BODY` 22 above the body; the cheaper carry only where the foam would pass `WHITE_CEILING` 250), and the gate that is a floor rather than a target. |
| `PedestrianCarry.kt` | Which walkers have an umbrella up and when that may change -- `CarSelection.offScreen`'s "only out of sight" rule taken over for people (`nextCarrying`); the rule itself, `wantsUmbrella`: in the rain every walker who can hold an umbrella holds one, with no share and no deal; and the canopy palette. |
| `CandidateNoise.kt` | The stable per-candidate pseudo-random values the stateless candidate model is built on: same slot, same value, every frame, with density thinning and colour-variant assignment deliberately drawn from uncorrelated streams. |
| `CloudCoverage.kt` | The coverage field the rain reads, refilled every frame from the clouds drawn (§4, "Precipitation reads a local density"), and which clouds a frame's rain falls from (`rainField`): the clouds drawn, or the theme's after a forecast's expiry. Nowhere else: with no cloud the field is clear (decision 98). |
| `PeopleDensity.kt` | How many pedestrians a density setting means, on the same pattern -- and the day/night crossfade model the car count borrows (`CarSelection.densityAt`): one "a crossfade, not a threshold" rule, two users. |
| `CarSelection.kt` | Which cars a density means: an explicit count from none at 0 % to every slot, filled in an order whose every prefix has the largest minimum loop gap, seeded per theme, applied per frame against each runtime's stored rank and only ever off screen. |
| `BusinessHours.kt` | How open a business is at a scene hour, to the minute: a switch that defaults to bitwise-off, `open == close` as always-open, wraparound spans; open from the opening minute, shut at the closing minute, its people out in the minute before (`peopleAt`) -- the glass's two seconds and the walks are the doorway's (`WindowWalk.Doorway`). Runs on `DayPhase.hour24` -- the hour that moved the sun -- never a clock of its own. Three groups, each with its switch and its hours: the towers, the shops (the restaurant, the bar, the shop) and the public buildings -- the school's hours, the fire station and the police station never closing (`Storefront.keepsHours`) -- a building by what it is (`SceneCustomization.opennessFor`, for a variant or for a `Storefront`). |
| `WindowRoster.kt` | Who stands at a building's windows and, in a house, which are lit at night, at each moment of the scene's clock: half a house's windows lit, theirs among them, the light going with the person; the number of people the one each building had (one where a house, a station or a hospital was dealt nobody, `neverEmpty`), in a house one of them now and then in the room out of sight, each one the same person from window to window; one change at a time every 30 to 60 s -- a person who moves, a light that fades to another -- walked forward through a building's own 240 states and back. Worked out once per building when the scene's objects are built, read per frame without allocating. |
| `HalloweenDecorations.kt`, `HalloweenDecorationTable.kt` | Where a house's or a shop's Halloween decorations hang, the one sequence the wallpaper and the gallery card both draw: one cobweb at an end of the top piece's roofline the drawing chooses (`cobwebCorner`, the right one mirrored), tinted by the building's walls (`webTintOn`: dark on a light wall, light on a dark one, at rest; `webTintAt`: across the dusk and the dawn the one turned into the other while the wall's luminance crosses 0.43 to 0.47, worked out from the walls' colours by day and at night and the frame's `dayBlend`, which the renderer and the card pass), and a jack-o'-lantern by every front door -- the generator's points, as the Christmas ones; which buildings wear them (the houses and the three shops). The pieces' origins are `HalloweenDecorationTable`, written by `tools/assets/halloween/build_halloween_deco.py`. |
| `NightOverDay.kt`, `LaughingMoon.kt`, `StillMoon.kt` | Halloween's moon, as arithmetic: the night by day -- the frame's phase made full night, the moon on the sun's path, the clock's hour kept for the opening hours --, the laugh, once a minute of the scene's clock for two seconds, its shake and its hop, and the still moon -- the phase with the moon in the middle, under the cloud band, on the arc's own terms, and how much of it is out without the night by day. The renderer keeps one night phase and one still phase a phase it is given (`PaperRenderer.nightOverDay`, then `stillMoon` through `StillMoonFrame`, which holds how much of the moon is out too), so a frame makes none. |
| `GroundedPrecipitation.kt` | The rain and the snow stopping on the ground of their distance (decision 138): each of the 240 candidates dealt, once, its landing (`CH_LAND`, the far share on the hills or the lake worked out per frame, the near share on a fixed line sorted once), its fall cut at its ground, the splash, the ring on the water, the flake lying a moment, still where it fell (`flakeSway`). `PaperRenderer.drawPrecipitation` hands it the frame after the hills (`beginFrame`, the far drops), `SceneObjectRenderer` draws the near ones back to front (`drawUpTo`, before each object, the road and the near row), `PaperRenderer` the rest at the end (`endFrame`). Nothing allocated per frame. |
| `LakeParasols.kt` | The parasols on the lake's shore, as arithmetic (decision 137): whether the lake has a shore (`shore`, the water 2.6 m above the crest's valley, the `Shore` *Show Parasols* reads), how many a group at an amount (`count`), each group's number at a hump of the crest (`groupNumber`: a group at every hump, the humps found once a stretch, `EndlessHills.Humps`), each parasol's deckchair or towel and its cloth, and who is under it at a moment (`visit`, a stay of 4 to 10 minutes, a gap of 2 to 5, walking up from behind the dune and back down, a friend standing beside a deckchair now and then). `SceneObjectRenderer.drawLakeParasols` draws them, `ThemePreviewScene.shoreParasols` the card's. |
| `BarTerrace.kt` | The bar's two tables before its shop window, as arithmetic (decision 136): where the tables and chairs stand from the door, who sits at each chair at a moment (`chair`, on the bar's own hours and the rain, `RESUME_SECONDS`; `Flips` remembers the last changes, so who is walking when the weather turns, even twice in a minute, finishes that walk), who stands at the shop window while a table is empty, the bar's people on its first floor only (`upperFloors`), the papers' colours at an hour (`shade`). `SceneObjectRenderer.drawBarTables`/`drawBarShowcase` draw them, `ThemePreviewScene.barTables` the card's. |
| `PaperGrain.kt`, `PaperGrainTile.kt` | *Paper grain* (decision 2): the crumpled paper over the whole frame as an overlay around the middle grey, equal on average over every 240 x 240 tile, moved with the street; on the GPU read by the one shader from a second texture (`glTile`, 121 x 121), on the Canvas one rectangle with the tile as its shader, the canvas moved under it (a shader's own matrix set again would make new objects each frame). The tile is **generated** by `tools/assets/paper/build_paper_grain.py`. |
| `VehicleDeck.kt` | The fleet's deck of ten cards (decision 123): a cyclic order shuffled from the deck's seed, a card taken at the wrap off screen, so every vehicle drives at every amount and never two of a special one. |
| `HeadlightCone.kt` | The headlights' light: three convex papers of warm light ahead of each moving vehicle's front lamp, with its lit lamps, none on a parked car. |
| `FallingGiftDrawer.kt` | The gifts Santa drops: four shapes with ribbon and bow, tumbling, landing with a squash and a shadow, resting and fading; their shape and paper from the fall already drawn, so the flights take no draw more. |
| `SwallowFlight.kt` | How the swallows fly (decision 107): the six poses of `tools/assets/birds/build_birds.py` in bursts and glides, a new height and way at every crossing, from beyond one edge to beyond the other. |
| `EndlessStreets.kt` | The street of a stretch (decisions 143, 144, 150): the theme's street laid again from the stretch's salt with its places free, every front of the seven kept clear of the crowns drawn and of the houses in front (`layoutWithin`, `FRONT_LIMIT`), at most twelve tries (`FRONT_TRIES`), each from the theme's candidates made with the try's salt (`sourceOf`, `builtInStreet`) and spread anew (`freed`); when every try fails the least covered stands, logged and counted (`fallbacks`); a saved theme's from the built-in or the random theme it came from, or from its own street. |
| `EndlessStreet.kt` | The endless street of one renderer: a ring of four stretch renderers by stretch number, the next built on a thread of its own (`PaperScrapeStretches`) before the scroll reaches it and handed to the drawing thread by one reference; a stretch not ready built on the drawing thread and counted (`misses`), one being built waited for. The stretches a new street's first frame shows are asked for where that frame starts (`warm`, from `PaperRenderer.syncObjectRendererWithTheme`), so the builder works on them while the frame draws what is behind the street. The stretches the ring holds off the screen move their doorways and bar tables on with every frame (`keptOffScreen`, `SceneObjectRenderer.endlessKeepHours`, decision 154), and every stretch's renderer takes the scene's rain and snow (decision 153). A stretch a jump puts out of the ring leaves the renderers built ahead (`ready`) too: it comes back built again and takes the hour at its first frame (decision 154). The scene's dice is shared by the four and keeps a stretch's roll when it comes back (`BuildingDice.keepOnReturn`, decision 145), as long as no stretch `RING` on or back has been drawn meanwhile: those roll in the same slots (`SceneObjectRenderer.endlessDiceBase`), and once one has been drawn the stretch's houses' shapes, places' buildings and towers' crowns roll again when it comes back -- written down and left as it is (decision 145). Neither a swipe nor the drift alone gets there (a swipe moves the street at most `PaperRenderer.HILL_PARALLAX` times `WallpaperSettings.PARALLAX_STRENGTH_MAX` of a screen, where a stretch is two; the drift never runs back: *Scroll speed* is read from the store and from a backup within `WallpaperSettings.SCROLL_SPEED_MIN`..`SCROLL_SPEED_MAX`, decision 162); home-screen swipes alternated with *Parallax strength* changes do, since a change keeps the street where it stands (`PaperRenderer.driftKeptAcross`): each round leaves it up to `HILL_PARALLAX` times (`PARALLAX_STRENGTH_MAX` less `PARALLAX_STRENGTH_MIN`) of a screen back, and some twenty rounds, more while the drift runs forward, bring it back. |
| `EndlessNearRow.kt` | The row below the road of a stretch, planned with its street (decision 147, `planTogether`): its own houses, trees, places and decorations, decision 105's quantities, its places free. |
| `EndlessHills.kt` | The hills of each stretch (decision 139): a phase of the three waves from the seed and the stretch, blended smoothly into the next; the lowest valley any crest can reach (`VALLEY_WAVE_BOUND`), which the parasols' switch reads (decision 137); the skyline's path built once a stretch (`buildPath`) and its humps (`Humps`). |
| `RainToSnow.kt` | *Turn rain to snow* (decision 140): the one rule by which the renderer holds its settings and its forecast with the rain read as snow and not as a thunderstorm (`scene`, `forecast`), and the exclusion with *Blood rain* (`allowed`, `bloodRainAllowed`, `resolved`: the first on stays; data with both keeps the theme's own side). |
| `PrecipitationLook.kt` | What falls in a frame and how it looks, as arithmetic: the forecast's rain or snow while Live Weather drives the scene, else the theme's; the blood rain's red and its double thickness on rain of either; the colour before the contrast rule. `drawPrecipitation` draws by it; `BloodRainLiveWeatherTest` makes it rain from an answer in Open-Meteo's format. |
| `ScarecrowTable.kt` | The scarecrow's drawing, **generated** by `tools/assets/scarecrow/build_scarecrow.py`: where its two pieces blit -- the scarecrow on its pole, the light of its carved head -- and its size, 2.4 m and 56.94 units tall, which the size table's `SCARECROW` row reads. Its candidates are the snowmen's (`SceneObjectCatalog.scarecrowsAt`), kept by a draw of their own (`scarecrowFraction`), and never written into a saved layout (`SceneObjectLayout.asSaved`, `CustomThemeData.kt`): the catalogue lays them again on the snowmen the street stands at every load (a saved copy's are those of the theme it was saved from: `SceneObjectCatalog.withSeasonalDecorations`). |
| `ChristmasDecorations.kt` | Where a building's Christmas decorations hang: a bulb on every point of its top piece's roofline, a tower's star on its highest point, a wreath on every front door, the strings under its sills (all of them up to four, three in four above, by the building's seed) with their four bulbs -- in its own piece units, from the generator's table. `inline`, so the wallpaper's draw path (`drawDecorations`, `drawWindowLights`) allocates nothing; the gallery card lays out the same points (`ThemePreviewScenes.decorations`). |
| `DoorShutter.kt` | The shutter of a shut building's front door, as geometry: how far it has come down, the sequence of its bands (`forEachBand`: the shadow paper, the face, the box, the slats -- the one the wallpaper and the gallery card both draw) and a band of the door's own outline between two heights, written into arrays the caller owns. Pure; `DoorShutterTest` holds it on every door of the neighbourhood. |
| `WindowWalk.kt` | How a person at a window walks out of it and into another: a building's windows measured once, the walk's pace and path (a house's windows are rooms, a business's floor is one room), the lights in step with the walker, and each business's doorway, which walks its people out and in at the hours one at a time -- out in the minute before the closing, in at the opening minute -- lights its glass over two seconds and darkens it only once the last is out, and takes its number and its glass at once across a cut (the hour jumping, the opening hours changed). Fills a reused array of figures per building per frame, reading the roster's clock once for the building (its lights too); past the building's longest move since the roster's last change it does not look for a walker. |
| `SpriteClip.kt` | The arithmetic of a sprite blit cut to a box on the GPU backend: the quad cut in the sprite's own coordinates and its texture rectangle in proportion ([`SceneCanvas.drawSpriteClipped`](#the-two-backends)). Pure, held on the JVM by `SpriteClipTest`. |
| `ChimneySmoke.kt` | The smoke over a house's chimney as numbers: four puffs born on the cap that rise, bend with the wind, grow and fade over eight seconds, each chimney on its own beat; light grey by day and a middle grey at night; and only where the autumn or the winter palette is on. |
| `TreeSpriteLayout.kt` | Where a tree's trunk, crowns, their snow and the bare branches sit, stated once for both the wallpaper renderer and the gallery preview, which builds its objects from the same sprites at the same offsets; `TreeSpecies` in it deals each leafy tree's kind (oak, drop, poplar, about 5/3/2 in 10), its side and its shade from the tree's seed, and holds each kind's crown bottom, half-width, lights and sway (decision 126). `PalmSpriteLayout.kt` does the same for a palm's two parts. |
| `NeighbourhoodTable.kt` | **Generated** (`tools/assets/buildings/build_neighbourhood.py`): what each of the nine building families is made of, as a list of slots, each holding the alternative pieces one instance may be dealt. A part is `FIXED` art, a `WALL_MASK`/`GLASS_MASK` weight summed at the blit, a `SNOW` layer, or a call-out (`LAMP`, `OCCUPANTS`) to a behaviour at the piece's own declared coordinates. `FAMILIES` maps the size table's rows to their families; `STOREFRONTS` the six buildings among the houses to theirs. A piece also carries where the Christmas decorations hang, measured off what it draws -- its roofline every 6 units (`roofX`/`roofY`, written for the top pieces), its highest point (`topX`/`topY`) -- and its front door (`BuildingDoor`: the door's box, the outline its card was cut to and the relief of its shadow), which the wreath and a shut building's shutter use. |
| `FirTable.kt` | **Generated** (`tools/assets/fir/build_fir.py`): the fir A's frame (72 x 126 units), where its drawing, its snow and its star are blitted from the trunk's foot, where its ten lights and its three presents go, and the card's three baubles -- from the same geometry the script draws `tree_fir`, `tree_fir_snow`, `tree_fir_star` and the Christmas icon's fir with. |
| `SpriteOccluderTable.kt` | **Generated** (`tools/assets/build_occluder_table.py`): where the ink is in every drawing an occlusion box has to speak for — the palm's three crowns, the three leafy crowns with their snow and the bare branches, the parasol's procedural fan — as a content box in object units plus the drawing's fullest row and fullest column. The layout pass and `ShopFrontVisibilityTest` both read this and build their own rectangle from it; `SpriteOccluderTableFreshnessTest` re-measures it straight from the PNG so it cannot fall behind a redraw. |
| `NeighbourhoodComposer.kt` | Deals one building out of that table — one alternative and one repeat count per slot, from the object's own stable identity — and stacks the pieces bottom-up. A slot with `heights` (the tower's body) gives each building one of its heights by a coin of its own (`heightIndex`), so the silhouette deal and the crowns are untouched. Read by **both** things that draw a building, the wallpaper and the gallery card, so there is one composer and no copy. `Deal` is owned and reused by its caller, so a scene does not allocate a list per building per frame. |
| `SceneColour.kt` | The one blend the colour rules are built from: `ColorUtils.blendARGB`'s arithmetic without the framework call, so `colorFor` and `windowGlassColor` run on the host and the JVM suite can evaluate them. `SceneColourBlendTest` (instrumented) proves the two identical over a sweep. |
| `SpriteCache.kt` / `SpriteCacheIndex.kt` | The bitmap cache and its bookkeeping. The index is `SpriteCache`'s own `private val` — ids, byte counts and LRU order in `IntArray`s, deliberately free of Android types so the eviction logic is unit-testable, and cleared by the same `clear()` the memory-pressure path calls. |
| `MemoryPressurePolicy.kt` | What an `onTrimMemory` level means for a wallpaper, as a pure decision. Notably `TRIM_MEMORY_UI_HIDDEN` is *not* treated as pressure, though its numeric value sits above `RUNNING_CRITICAL`: for a wallpaper it only means the settings screen closed. |
| `TintFilterCache.kt` / `IntLruSlots.kt` | A bounded, exact-LRU cache of `PorterDuffColorFilter`s keyed by colour, so a tinted blit does not allocate a filter per sprite per frame. Global, and therefore `@Synchronized`; released on `RELEASE_ALL`. |
| `GradientShaderCache.kt` / `IntKeyLruSlots.kt` | The same pattern for gradient `Shader`s, with a multi-component key because a gradient is three to five numbers rather than one; a radial glow's centre is not among them, since the canvas is moved to it and a glow that travels keeps its shader. Owned **per `CanvasSceneTarget`** rather than globally, so a draw call takes no monitor. `CanvasGradientAllocationTest` checks that it builds one `Shader` per distinct gradient. |
| `CircleTable.kt` | The cosine and sine of every angle a tessellated circle is cut at, 8 to 64 slices, built once with the loop's own expression: the same floats the loop computed, without a `cos`/`sin` per slice per frame. |
| `SpriteEntryIndex.kt` | `GlTextureCache`'s `(resId, level)` → entry lookup, an open-addressing hash in primitive arrays; `SpriteEntryIndexTest` holds it to the answers of a linear scan. |
| `WakeLatch.kt` | Where the render thread waits while hidden: a count bumped by every wake and read before the inputs, so no wake is lost and the park needs no deadline. |
| `PaintAlpha.kt` | `setAlphaWithoutAllocating`: `Paint.setAlpha` as a write of the colour's alpha byte, because Android 10's `setAlpha` allocates on every call; `setColourWithAlpha`: a colour and its alpha in one `setColor`, the state the colour and then `setAlphaWithoutAllocating` leave. |
| `DayPhaseCache.kt` | The engine's day phase, recomputed only when the hour or the sun's times change; the moon's phase is written into the one it holds. |
| `FirstFrameGate.kt` | Holds an engine's first frame until its settings and saved themes have arrived, or 2 s. |
| `ShopPlanTable.kt` | **Generated** (`ShopPlanTableTest`): where the twelve built-in themes' own streets' five places among the houses stand, and where each tree the plan moved stands. A saved built-in theme is recognised by its places (`StorefrontStreet.builtInStreetOf`); the stretches do not read it. |
| `CloudCoverFade.kt` | How the sky gets from one cloud cover to the next without the change being a single frame: the cover itself moves at a fixed rate, and each cloud's opacity eases in or out. Both eases are linear, so they arrive and stop, and the first frame snaps, so a fresh engine and every golden draw the sky they were handed; after a frame with no cloud placed or showing (`clearSkyDrawn`) a cloud seen for the first time fades in from nothing. While any cloud is still drawn (`anythingVisible`) the sky is not cloudless, so the rain stops with the last one. |
| `RainbowFade.kt` | How much of the rainbow Live Weather lets through, eased (decision 110): when the forecast starts or stops rain, snow or a thunderstorm, or leaves the scene, the level moves linearly to 0 or 1 over `CloudCoverFade.FADE_SECONDS`, the clouds' own constant; it arrives exactly, the first frame snaps, and it runs on the scene's clock. `PaperRenderer.drawRainbow` asks it every frame, whether or not the rainbow is drawn, and multiplies the rainbow's visibility by it; the switch and the opacity act at once, and the day/night fade is applied beside it. One float. |
| `GlLifecyclePolicy.kt` | The GL backend's lifecycle rules as pure decisions: one render thread per engine rather than per surface, how many times a working context may be rebuilt before the engine falls back to `Canvas`, when a memory trim may run (only with a context current) and when a frame that failed is no failure of the GPU's, its window gone or changed meanwhile (`windowChangedMeanwhile`); when the `Canvas` loop may run (`canvasLoopMayRun`), whether a fall-back to `Canvas` is taken (`mayFallBackToCanvas`) and what counts as visible (`countsAsVisible`). |
| `PeopleColours.kt` | What colour each of a person's four regions wears, dealt afresh each time a walker crosses the scene and deterministic in theme, person and crossing. |
| `PeopleLayerTable.kt` | **Generated** (`tools/generate_people_layers.py`, which also writes the artwork): which drawables make up each person, the fixed art and one weight mask per colourable region. |
| `PrecipitationContrast.kt` | The rule that carries the rain's colour away from the sky it falls across (`standOffFromSky`), kept outside the renderer so the JVM test measures the function the renderer draws with. |
| `DistantHouses.kt` | The round mountain's surface the village stands on (`surfaceY`, `slope`) and each mountain's seed (`seedFor`). |
| `DistantVillage.kt` | The village on each mountain (decision 52): two to six houses by the amount, laid out once a frame into fixed arrays -- two rows, each house its own size, roof and chimney, a church from three houses up, every top inside the slope -- and drawn far to near by their feet with flat shapes; the walls in the houses' colours or the village's own, the snow on the top of the roofs under the winter palette (decision 135); shared with the gallery card. |
| `StarField.kt` | The stars (decision 120): `StarAmount` (*# of Stars*, 4 to 400, and the reading of the older linear values), `StarSky` (a theme's seed and four colours), `StarField` (a pool of 400 laid out once per screen and sky, the first n drawn; dusk and the moon; a point a disc of the atlas, a cross or a five-pointed star its drawing, `star_paper_cross` or `star_paper_five`, turned and sized by the canvas) and `ShootingStars` (pure functions of the clock). |
| `WaveCrests.kt` | The sea's crests in bad weather (decision 125): thirty in five rows, how many, how big and how quick by the weather, laid into the lake pass's slots. |
| `PaperMountain.kt` | The round mountain of paper (decision 127), drawn by the wallpaper and the gallery card. |
| `CarShell.kt` | The four bodies (`COMPACT`, `SALOON`, `ESTATE`, `BUS`), every number read off `VehicleShapeTable` by the body's ordinal, its drawings (the body, the glass, the roof snow and, for the three cars, the panes' cream frames), and the deal that gives a plain car its body from its identity: the bus is the near lane's first slot (decision 123). |
| `SeatedOccupants.kt` | Who sits in a vehicle: the driver's and the passenger's kind, skin and outfit from the car's identity, and the bus's passengers seat by seat from the same deals. |
| `VehicleShapeTable.kt` | Where every part of the cars and the bus stands, written by `tools/assets/vehicles/build_cars.py`; `CarShell` reads it. The numbers the generator draws with and the renderer places with in its own constants (the road, the wheels' radii, the frame's width and colour, the seats) are held equal by `VehicleDrawingNumbersTest`, which also measures the drawings where the renderer puts them: each wheel a disc of its radius about its turning point, each car's frame centred on its panes' edges. |
| `ClothesCalendar.kt` | The clothes calendar (decision 130) and `dressedFor`, which the service asks with the date. |
| `BuildingGroundContrast.kt` | The measure the towers', shops' and public buildings' starting colours are judged by: CIE76 ΔE against the ground behind them, at least 20 by day and 10 by night. Read by the tests and by `BuildingColourDice`; never by the drawing: a colour the user picks is drawn whatever it measures. |
| `BuildingColourDice.kt` | The starting colours of the towers, the shops and the public buildings of a theme that is not built in and not a copy of one (decision 53): one pair a group rolled from the theme's id, thrown again while `BuildingGroundContrast` does not clear it, at most 64 times; `rerolledOver` rolls again, on a new ground, a group whose colours are still the die's, on this ground or as the 6.0 read it (`groundAsItWasRead`; `WallpaperPrefs.editingGround`), and `WallpaperPrefs.resetCategory` rolls it on the ground there is now. |
| `SilhouetteDeal.kt` | Which of its category's silhouettes each building slot was dealt: a stratified deal over the slots (`SeededBalance.rankOf`) rather than a hash per slot, so a street shows a spread of silhouettes rather than a clump. |

### Other packages

- `Bounded.kt` (the package root) — `readAtMost`, the one bounded read for every text the app
  downloads (the JSON replies, the release checksum) and every document it imports: past its cap it
  returns `null` rather than a truncated text, which every caller treats as "not something I can read".
- `icon/SeasonalIcon.kt` — the six launcher icons as an enum, the one place a `CalendarWindow` and
  an icon are tied together, and `SeasonalIconRules.iconForDate`, which is pure and JVM-tested.
- `icon/LauncherIconSwitch.kt` — the `PackageManager` side: reads the six components' enabled state
  and writes only what differs, always with `DONT_KILL_APP`.
- `icon/SeasonalIconController.kt` — when it looks: `ACTION_DATE_CHANGED` and its two siblings,
  through the wallpaper service's one receiver for them (`PaperWallpaperService.dateReceiver`), a
  settings change that moves the calendar, and an engine coming on screen. All three arrive on the
  main thread and the work is binder calls, so it owns one single-thread executor: off the
  wallpaper's main thread, and serialised rather than racing.
- `prefs/WallpaperPrefs.kt` — main DataStore store, exposes `settingsFlow`. Each reset of the settings
  screen is one function and takes what its page shows: `resetCategory` (the Trees page's
  takes the palms too), `resetDecorations` (Seasons & decorations, the snow and leaf piles included,
  the palms not), `resetAllCategories` (the theme's whole scene; Motion is every theme's and stays).
  An edit to a theme saved in the gallery starts from its saved look (`savedLookFor`). A saved theme deleted takes its edits
  and the choice of it (`forgetSavedTheme`), and choosing a theme removes the edits of every random theme but the one chosen
  (`chooseTheme`). A density moved by day first writes the night's where it was read (`pinNightDensity`). `readSettings`
  reads the store once and gives `null` when it cannot be read just now (an `IOException`), where
  `settingsFlow` would serve a fresh install's settings: a backup, a restore and the settings' icon at
  their opening read it. A setting outside its control's limits is read from the store as the control
  would write it (`settingsOf`, decision 162; §4, "Backup and theme-share formats"). A place's name and
  the three API keys are at most `AppBackup.MAX_TEXT_SETTING_CHARS` (4 096) characters, cut by one function
  where they are written and where the store and a backup are read (`keptText`), so a backup gives back each.
- `prefs/CustomThemeStore.kt` — separate DataStore for custom themes/overrides; `readOnce`, the
  saved themes read once, or `null` when the store cannot be read just now.
- `prefs/PrefsRecovery.kt` — what every DataStore does when its file cannot be read: a corrupt file
  is rewritten empty, once, and only that store falls back to its defaults; a read that fails for an
  I/O reason serves defaults for that emission only and touches nothing; anything else is rethrown.
- `prefs/BoundedImport.kt` — reads the document a user picks for an import through `readAtMost`, with
  a cap far above anything the app writes.
- `prefs/WholeFileExport.kt` — writes a backup or a theme file as the whole of the document the user picked: the file
  emptied first (`"wt"`), or with `"w"` where its provider does not know it.
- `location/DeviceLocationKind.kt` — the two device positioning systems, each bound to exactly one
  `LocationManager` provider and one permission. `NETWORK` is cell/Wi-Fi with
  `ACCESS_COARSE_LOCATION` and **never** substitutes GPS; `GPS` is the GNSS receiver with
  `ACCESS_FINE_LOCATION`, asked for together with `ACCESS_COARSE_LOCATION` (from Android
  12 a request for the precise location alone is ignored).
- `location/DeviceLocationAccess.kt` — what the phone lets PaperScrape do with its
  position for one kind, read from the phone (the two permissions and the location switch), never
  from the preferences: `ALLOWED`, `NOT_ALLOWED`, `APPROXIMATE_ONLY` (GPS with only the approximate
  location), `LOCATION_OFF`. `mayUsePosition`: no position from the phone at all without the
  permission, and the last saved one while the location switch is off.
- `location/LocationRequestThrottle.kt` — one real request for the phone's position an hour while the phone answers,
  process-wide; after a request that brings nothing, tries 5, 15 and 30 minutes later, then the hour,
  and round again (a cancelled request counts as one
  that brought nothing, `counted`); a source the user has just chosen, and the settings page's *Update location
  now*, are asked at once, past the wait (`forceRequest`), and start the tries afresh. Pure, JVM-tested over every
  combination.
- `location/DeviceLocationProvider.kt` — **one fix, asked for when something needs it.** Not a
  subscription: `currentFix` prefers a cached fix under 15 minutes old (no radio at all), otherwise
  makes one bounded `getCurrentLocation` request (API 30+) or a self-removing single update below
  that -- only if `LocationRequestThrottle` allows it (the decision is `plan`, pure:
  the permission, the system's cached position, the provider, then the throttle) -- and returns `null` rather than
  trying a different provider. A position older than the one saved is not taken over it (`DeviceFixAnswer.savedIsNewer`). `heldFix` reads the position the phone already holds for the source, with no request and
  no radio (decision 101). `access` reads the phone's answer for a kind (`DeviceLocationAccess`). `positionNow` is
  *Update location now* (decision 111): asked by the *Weather & time* page itself, which is on screen, past the
  throttle's wait, at most 60 s from the tap with the wait for the lock included (`TAP_TIMEOUT_MS`, `tapTimeoutAfterWait`;
  longer than the engine's request: a cold GPS receiver outdoors takes half a minute to a minute), a position the phone took in the last minute (`TAP_MAX_AGE_MS`) taken with no radio;
  cancelled with the page, it counts as a try that brought nothing and returns nothing.
- `location/LocationRequestLock.kt` — **one search for the phone's position at a time, in the whole process.** The
  home screen's engine, the picker's preview and the page's *Update location now* run in one process; each search waits
  on one `Mutex` for the one before it, so the radio is never asked twice over, and one that waited finds what the first
  brought in the system's cache (`currentFix` takes a young enough cached position without a request). A caller whose
  request depends on what the one before found (the engine's force, spent once the phone has been consulted for the
  user's choice) reads it inside the lock. Cancellable while waiting.
- `location/SearchPerChoice.kt` — the engine's settings collector starts **one search per choice of source**: the
  collector runs on every write to the store, and while no position is held each run would start a search; a write
  while one runs for the same source (the engine publishing its weather status, the page writing anything) starts none.
  Another source chosen meanwhile gets its own; once a search has ended the next write may start one again, under
  `LocationRequestThrottle`'s waits. Main thread only.
- `location/LocationSource.kt` — which of the four mutually exclusive sources a held fix came from
  (`NONE`, `NETWORK`, `GPS`, `CUSTOM`). `GPS` and `NETWORK` are separate values so switching between
  them invalidates the held fix, exactly as switching to or from `CUSTOM` does.
  The engine invalidates the fix when the source changes, so a custom location cannot outlive a
  switch to phone location and keep Live Weather querying the old coordinates. It also
  drops a fix from the phone the moment the phone stops allowing it (`SolarDaySchedule`'s
  `FORGET_DEVICE_POSITION`), and asks the phone nothing at a fixed hour.
- `location/LocationLabelResolver.kt` — reverse geocoding through the platform `Geocoder`, which
  needs no network where a device supports it. Its `format` is separated out and pure: the label is
  `"<place>, <country>"`, place being the narrowest field the geocoder filled
  (`locality` → `subAdminArea` → `adminArea`), names untransformed in the device's locale, and a
  city-state's duplicate collapsed to one word.
- `location/LocalityLabelCache.kt` — *when* a fix is worth geocoding, kept apart from
  *how* it is geocoded so the policy is JVM-testable. A 1 km threshold (above Network-mode jitter,
  and equal to the row's own two-decimal display so the cache cannot hide a change the row would
  show), successes that never expire, failures retried after 60 s and never stored as labels, and a
  request counter so a slow lookup for the previous position cannot overwrite the current one.
  Nothing here polls; it only ever suppresses work.
- `location/CityGeocoder.kt` — forward search by city name, through Open-Meteo's keyless geocoding
  API (the same provider Live Weather uses, and the same `HttpURLConnection` style). The response
  parser and the small in-memory search cache are separated from the network call so both are
  unit-testable.
- `location/AwaitOnce.kt` — `awaitOnceOrNull`, which turns a callback platform API (the geocoder's)
  into a suspend call that always completes, completes once, and stays cancellable.
- `location/Coordinates.kt` — how a latitude/longitude pair is written for the user to read back:
  always in `Locale.US`, so a decimal comma cannot make two numbers read as four.
- `weather/` — the Live Weather pipeline, one step per file:
  `provider → normalised WeatherObservation → WeatherRepository → cache/scheduler → scene`.
  - `WeatherProvider.kt` — the interface every service implements, plus `WeatherProviderId`
    (stored by string id, not ordinal), `WeatherFetchResult` and `WeatherFailure`. A provider owns
    its endpoint, its query and its response shape and nothing else: not the schedule, not the
    cache, not the preferences, not the renderer.
  - `WeatherObservation.kt` — the normalised model every provider produces: temperature, cloud
    cover, precipitation, rain, showers, snowfall, a normalised `WeatherCondition` and when it
    was received (`observedAtMillis`). Every measurement is nullable because "not reported" and
    "reported zero" are different facts the mapping depends on.
  - `OpenMeteoProvider.kt` — **the default, and the reason Live Weather works out of the box.**
    Keyless free tier; a key only upgrades the endpoint, and neither state is a failure. Splits
    precipitation into rain/showers/snowfall, which is why the model has room for it. Its free
    service is licensed CC-BY 4.0 for **non-commercial** use, which is the one thing the keyed
    providers exist to give an alternative to.
  - `WeatherApiComProvider.kt` — WeatherAPI.com's `/v1/current.json`.
    **Requires a key** (no anonymous tier), which is why
    `WeatherFetchResult.MissingApiKey` exists: without one no request is made at all. No key for it
    is compiled into the app; the user's own lives in their DataStore. Its condition
    vocabulary is published as machine-readable JSON — committed as a test fixture, with every one
    of its codes walked by a test. Reports one `precip_mm` and no snow
    depth in the realtime object, so `showersMm` and `snowfallCm` stay null rather than zero.
  - `OpenWeatherProvider.kt` — OpenWeather's **Current Weather Data** API (`/data/2.5/weather`).
    **Requires a key**, and none is compiled in. Deliberately *not* One
    Call: that product requires a payment card on file even for its free allowance, and everything
    it adds over this endpoint is data the scene has no use for. Its condition ids are
    **structured** — the hundreds digit is the category — so the mapping is a `when` over `id / 100`
    plus four named exceptions (511 freezing rain inside the Rain group, 611-616 sleet inside Snow,
    and the two shower ranges), and an id the vendor adds later still lands in the right group.
    One unit trap: `rain.1h` and `snow.1h` are documented as always millimetres per hour whatever
    `units` says, while the model's `snowfallCm` is centimetres, so the snow figure is divided by
    ten.
  - **Three providers, one default, no fallback.** The renderer never learns which one answered.
  - **Provider selection is a string id, and an unknown one reads as the default.** An install that
    names a provider this build does not have lands on Open-Meteo, with no migration
    code and no broken state — a keyed provider whose key is gone would be worse than the keyless
    one. There is deliberately **no automatic fallback between providers** at fetch time: the
    selection stands and the failure is reported, because silently answering from a different
    service makes "which provider am I using" unanswerable.
  - `HiddenWeather.kt`, `HiddenWeatherJobService.kt`, `HeldWeatherStore.kt` — **the hidden hour's weather**
    (decision 99): a job of the phone's scheduler (1517, every hour, with a network) asks the selected provider from the
    last position known, no position asked for; `HiddenWeather.skip` holds every reason it asks nothing, as arithmetic
    (`HiddenWeatherTest`). A key rejected again and again is one: its rejections in a row are kept beside the answers
    (`KeyRejection`, with a mark of the key), and the job waits 2, 4, 8 and 16 hours, then a day (`rejectedWaitMillis`). **It stays in the calendar only while Live Weather is on at the real time and PaperScrape is the
    wallpaper** (decision 163). Not persisted, it is put in each time the wallpaper's service starts (`onCreate`,
    `HiddenWeatherJobService.reconcile`: put in unless there, and a job put in is due at once). A run that finds Live
    Weather off or a fixed hour, or another wallpaper (`OFF_OR_FIXED_HOUR`, `NOT_THE_WALLPAPER`,
    `HiddenWeather.cancelsTheJob`; the wallpaper read off `WallpaperManager`, `isTheWallpaper`), takes it out once it is
    finished: the cancel is posted to the main thread behind `jobFinished`. The engine takes it out when applied settings
    go from wanted to not wanted (`HiddenWeather.wanted`, `HiddenWeatherJobService.cancel`), and puts it back
    (`putHiddenWeatherBack`, `reconcile` with `onlyAsTheWallpaper`) at its loop's first park after a showing and when the
    screen goes off with no showing since that park (`screenOffReceiver`, `PaperEngine.onScreenOff`) -- never as the
    picker's preview, and only once its first settings are applied. The log's "job: cancelled" says a cancel was asked,
    whether or not the job was there; the calendar itself is read with `adb shell dumpsys jobscheduler`. A run that finds
    the job not needed by mistake (the phone not saying which wallpaper is set, or Live Weather turned on and the screen
    off at the instant a run reads it off) leaves it out until the next hiding after a showing or the next screen off --
    written down and left as it is (decision 163). `HiddenWeatherCalendarTest` holds the rules,
    `HiddenWeatherCalendarWiringTest` the job's and the engine's lines, `HiddenWeatherJobCalendarTest` the phone's own
    scheduler. Every real answer is kept in one small file of the app's, and `WeatherRepository.fetchCurrentConditions`
    hands back an answer under an hour old for the same place, provider and key instead of asking; the loop's timer
    counts from it. After *Update weather now*, only one from after the tap (`weatherKeptSince`).
  - `WeatherSnapshotMapper.kt` — observation → `LiveWeatherSnapshot`, the renderer's vocabulary.
    **A measurement, where one exists, is the answer.** The summary code only chooses the *kind*
    when a positive total has no breakdown to explain it, and only decides whether anything falls
    at all when the provider reported no measurements — otherwise four readings of zero would keep
    being outvoted by a code, and a dry afternoon would rain.
    `isThunderstorm` carries the same requirement: it means "the scene should storm", so the
    lightning flash cannot fire over a scene with nothing falling in it.
  - `WeatherRepository.kt` — dispatches to the selected provider. **No silent fallback between
    providers:** a failure is reported as one and the selection stands. One request at a time in the process
    (`oneAtATime`): the second of two that begin together, an engine's and the job's, finds the first one's answer kept.
  - `LiveWeatherStatus.kt` — what Live Weather is actually doing (`OFF`, `OK`, `NO_LOCATION`,
    `MISSING_API_KEY`, `REJECTED_API_KEY`, `FAILED`, `STALE`, `RATE_LIMITED`, `RATE_LIMITED_STALE`,
    `REFUSED`, `REFUSED_STALE`), written by the service and read by the settings screen. `RATE_LIMITED`
    (`_STALE`: with the last conditions still driving the scene) is a provider that answered that its
    limit is reached -- HTTP 429, or WeatherAPI.com's 403 with error code 2007. `REFUSED` (`_STALE`
    likewise) is a provider that answered and refused the request itself (`WeatherFailure.REQUEST_REFUSED`). `REJECTED_API_KEY` means an HTTP 401, another
    403, or Open-Meteo's 400 for a key it does not know: a provider that answered and refused the credential, which is not the same fact as one that could not be reached, and
    folding the two together would make a not-yet-active OpenWeather key report itself as a
    network failure. It sits before the "is a snapshot still in effect" question, like
    `MISSING_API_KEY`, because an old observation on screen does not change what the user must do.
    The settings screen draws the *Live Weather* switch off on two of these answers
    (a refused key, no position from the phone), so the service forgets the one it published --
    and says `OFF`, "not known yet" -- whenever the inputs it was about change (`LiveWeatherInputs`
    or the location source), and drops the forecast it drew in the same moment; a pass whose fetch
    began before such a change keeps, draws and publishes nothing; otherwise a key typed in a moment
    ago would read "not accepted" until the wallpaper was next on screen. Of two wallpaper engines at
    once (home and lock screen apart, a second screen) only the one last on screen writes it
    (`engine/WeatherStatusWriter.kt`).
  - `LiveWeatherInputs.kt` — which settings force an immediate fetch rather than waiting for the
    hourly refresh: the switch, the provider and the selected provider's key
    (`WallpaperSettings.apiKeyForWeatherProvider`, the key the request is made with); another provider's key is not one
    (decision 108). Pure, so the list cannot quietly fall behind the settings.
  - `WeatherHttp.kt` — the one `HttpURLConnection` JSON GET every provider shares, and the pure
    status → `WeatherFailure` mapping. A 400 whose body gives Open-Meteo's reason about the key
    ("The supplied API key is invalid.") is a refused key (`UNAUTHORIZED`), as a 401 is. Any other
    4xx but 403, 408 and 429 is `REQUEST_REFUSED`: the provider answered and refused the request itself,
    and asked again it answers the same, so like a refused key or a provider's limit it waits for
    the hourly refresh; a 408, a 5xx or a request that did not get through is tried again sooner
    (2, 4, 8, 16, 32 minutes). On the settings screen a refused request has lines of its own
    (`LiveWeatherStatus.REFUSED`, `REFUSED_STALE`): the provider refused the request, and PaperScrape asks
    again about once an hour.
  - `LiveWeatherSchedule.kt` — what the Live Weather loop does next and whether what it holds may
    draw: `decide` returns the status and the snapshot together, so the settings screen and the
    renderer cannot disagree about whether the forecast drives the scene; also the retries after a
    failure, the showing that asks at once and its quick retries (`dueOnShowing`, `QUICK_RETRY_DELAYS_MILLIS`), and how
    old a snapshot may be. Pure.
  - `ShowingRefresh.kt` — what the loop holds for the showings: the last success, whether the last answer was a refusal,
    the showings answered and the quick retries of the current one; asked once a pass (`asks`), told every answer
    (`answered`). Pure, the clock handed in.
  - `WeatherRequest.kt` — what a provider URL carries: coordinates rounded to two decimals, and the
    key URL-encoded.
- `update/UpdateChecker.kt`, `update/UpdatePrefs.kt` — GitHub Releases API. A check sends the `ETag` of the last reply
  kept for the installed version (`If-None-Match`; `SavedUpdateReply`, which `UpdatePrefs` keeps in a DataStore file of
  its own, `paperscrape_update_reply`), and a 304 with no body returns the kept answer; the notes are every newer
  release's, whole, read across the list's pages (30 releases each) until one names the installed version, at most
  `MAX_PAGES`. **A refusal of GitHub is read as one**: a 429, or a 403 with `Retry-After` or with
  `X-RateLimit-Remaining: 0` and `X-RateLimit-Reset` (`rateLimitedUntil`), is `Unreachable(RATE_LIMITED)` with the
  moment it ends when GitHub gives one (`Retry-After`, or `X-RateLimit-Reset`; a 403 with no requests left and no reset
  is the limit too, with no moment), kept in `UpdatePrefs`' own store (`paperscrape_update_prefs`,
  `update_limited_until_millis`), and no check is made before that moment (`honourLimit`). A reset, a moment of GitHub's clock, is
  taken as at most an hour ahead (`LIMIT_LASTS_MILLIS`), a `Retry-After`, a length of time, as at most a day
  (`LONGEST_WAIT_MILLIS`): a phone's clock days behind does not stop the checks for those days. The button of *Advanced &
  about* and a tap on the notification ask anyway, and the button's message gives the hour (or "Try again later" when
  GitHub gave none). Every call writes one line under the log tag `PaperScrapeUpdate` (`UpdateCheckLog`), in the release
  build too: the outcome, the last reply's HTTP code and the requests GitHub says are left -- `update check: up to date
  (unchanged), HTTP 304, 52 requests left` -- and nothing else. **One request for one moment**: one check
  is on the network at a time in the process, and a check that finds another there waits for it and takes its answer,
  whoever asked; a check nobody asked for this instant (`takeRecentAnswer`: the settings screen opening, a run of the
  job) also takes an answer GitHub gave less than `RECENT_ANSWER_MILLIS` (a minute) ago. Neither makes a request, and
  the line says so: `update check: not made, answered by the check of 14:25:52`.
- `update/UpdateNotificationPolicy.kt`, `update/UpdateNotifier.kt`, `update/UpdateCheckSchedule.kt`,
  `update/UpdateCheckJobService.kt` — the optional check every three hours and the notification it posts. **The check
  is a periodic job of the phone's `JobScheduler`**, so it runs whether the wallpaper is on screen or not: `UpdateCheckJobService`, every `UpdateCheckSchedule.PERIOD_MILLIS`
  (3 h), with a network, kept across a restart of the phone (`setPersisted`, `RECEIVE_BOOT_COMPLETED`; a phone whose firmware
  force-stops the app at a restart, as the BV6600's does, cancels it there), backing off
  from two minutes when a check found nothing out, one run at a time (a `Mutex`), and after a refusal of GitHub one
  run (`ONE_RUN_JOB_ID`) just after the moment GitHub gave. The periodic job is due in the last quarter hour of each
  period (`setPeriodic(PERIOD_MILLIS, FLEX_MILLIS)`), so it is first due a period after it is scheduled: with
  `setPeriodic(interval)` alone its window is the whole period, open at once, and a caller that checks by itself and
  puts the job back would ask GitHub twice in one instant. On Android 10 a run made
  more than half an hour after its window counts for the next window too (`JobSchedulerService`'s rule for a window
  shorter than the period), so with the phone asleep for long the checks come further apart. `UpdateCheckJobs.reconcile`
  schedules it while both update switches are on and cancels it otherwise -- and leaves it as it is when the store
  cannot be read for a passing reason (`readUpdateSwitches` gives null, not a fresh install's switches); the switches
  call it, and so do the wallpaper service's `onCreate` and the settings screen when they start, because a force stop
  cancels every job of the package. **Each of those is one check at once, never two**: the job's own run when *Notify
  me* comes on or the wallpaper's service puts the job back, the settings screen's check when *Check for updates when
  I open PaperScrape* comes on or the screen opens (`checkAtOnce` false: the screen checks by itself; an opening is
  `ui/SettingsOpenings.kt`'s, never a return from a page the settings started). A run of the job
  asks GitHub only while the phone would show its notification -- the permission on Android 13+, PaperScrape's
  notifications and the channel on in the phone's settings (`UpdateCheckSchedule.beforeCheck`) -- and tries again on
  the back-off when the switches could not be read. A tapped notification's check is not started again when the stored
  settings replace the screen's first value. The button of *Advanced & about* shows "Checking..." and takes no tap while
  its check runs (`UpdateUiState.Checking`, set before the check starts). `UpdateCheckSchedule` holds the job's rules and the policy object every other one
  (permission by SDK level, snooze, one notification per tag), with no Android type in either, so both are
  JVM-tested; the notifier is the channel, the notification and the `PendingIntent` that opens the existing update
  dialog. The channel is `update_new_release`, at `IMPORTANCE_DEFAULT` with no sound, no vibration and no light: in
  the status bar, the shade and on the lock screen. The channel of before, `update_available` (`IMPORTANCE_LOW`:
  folded among the silent ones at the bottom of the shade, not on the lock screen), is deleted when the new one is made, and a user who had turned it off finds the new one off
  (`channelImportance`): a channel's importance cannot be raised by the app, only a new channel can start higher.
  The small icon is `ic_stat_update`, in the app's colour. A notification takes back the ones of other releases, and the
  update dialog opening in the app takes back all of them (`UpdateNotifier.cancel`). The policy also draws the *Notify me about new versions*
  row (`notifyRow`): on only when a notification can arrive -- the automatic check on and the phone letting
  PaperScrape post -- and otherwise off, with the line and the tap (the permission dialog, the phone's notification
  or channel page from `UpdateNotifier`) for what is missing. It asks for no wallpaper.
- `update/ReleaseNoteParts.kt` — a release note's two parts from v5.22 (decision 131): the short part before `<details>`, the whole note inside it, the markup's lines taken out. The form's limits (six lines, 500 characters) are `ReleaseNoteFormTest`'s, and the release workflow checks them too.
- `update/ReleaseAssets.kt` — which attachment is the APK and which is its checksum (exact names),
  how a `sha256sum` file is read, and whether a downloaded package may be installed. All pure, all
  unit-tested: these are the parts that fail silently.
- `update/ApkDownloader.kt` — streams the APK to `cache/updates` while hashing it in the same pass,
  and `ApkInstaller`, which hands the verified file to Android through a `FileProvider` URI scoped
  to that one directory. No silent-install path exists. The installer is started through
  `startActivityOrSay` (`ui/MissingApp.kt`), as every page of another app the settings open: on a
  phone without one a line says so for a few seconds, and the settings stay as they were. The file stays there through the handover
  (the installer reads it while its own screen is open); `pruneInstalled` deletes it at
  the next start of the wallpaper's engine or of the settings screen once the running version has
  reached it, and keeps one that is still newer (`ApkCachePruneTest`).
  `downloadAndVerifyTo` is the same download with no `Context` in it, which is what makes the
  failure modes JVM-testable against a local HTTP server (`ApkDownloadPathTest`). It reports a
  `DownloadPhase` -- `Downloading(percent)` then `Verifying` -- because the digest comparison and
  the package parse after the last byte are a visible pause, not part of the download.
  `AdvancedScreen` starts the download from an effect keyed on the release's tag, with a guard
  against a second run while one is under way, and runs the transfer in the settings screen's scope
  so it outlives the effect; `runDownload` restores an actionable state on cancellation.
- `ui/` — the settings UI, one file per destination:
  - `SettingsActivity.kt` — the activity, edge-to-edge, wraps everything in `PaperScrapeTheme`. Every
    page of another app the settings start -- `startActivity` from the activity or a screen, and the
    result launchers of the imports, the exports and the install permission -- goes through its
    `startActivityForResult`, which marks the start for `SettingsOpenings`. Its manifest entry takes
    every configuration change the phone can make around the user itself (`configChanges`: the
    orientation and sizes, `uiMode`, density, font scale and weight, layout direction, locale, a
    keyboard, navigation or touch screen, the colour mode, a SIM's `mcc`/`mnc`, the grammatical
    gender, `assetsPaths`): none picks one of the app's resources, and Compose reads the new
    configuration by itself, so a download under way is not cut by the activity being recreated.
  - `SettingsOpenings.kt` — which of the activity's ON_STARTs is an opening, the moment *Check for
    updates when I open PaperScrape* checks again. Not the first (the screen checks as it comes up),
    not the return from a page the settings started, not the screen turned on again with the
    settings in front (`PowerManager.isInteractive` at the ON_STOP); every other one -- the launcher
    icon or the recent apps after Home, a return after another app came to the front by itself. A
    page that only paused the settings (a chooser) leaves the next leaving an ordinary one. Leaving
    such a page for Home and coming back by the icon is the same ON_START as Back, and is not an
    opening. Pure, JVM-tested.
  - `SettingsScreen.kt` — the home screen and the routing between the six destinations. It counts the
    openings and reads the date at every ON_START and at midnight, and hands that date to the
    destinations that read one: the Holiday calendar's window of today and its Easter dates, and World &
    scene, whose People page asks `SettingsUiModel.winterClothes` for that day (decision 160). It draws
    nothing until the stored settings and the saved themes have been read, or 2 s, as an engine's first
    frame waits (`FirstFrameGate.WAIT_LIMIT_MS`); the logic under it starts from a fresh install's settings.
  - `WeatherTimeScreen.kt`, `SeasonsScreen.kt`, `WorldSceneScreen.kt`, `AdvancedScreen.kt`,
    `ThemeGalleryScreen.kt`, `HolidayCalendarScreen.kt` — one destination each, all drill-downs from home.
  - `MissingApp.kt` — `startActivityOrSay`: a page of another app (a browser, the file picker, the place
    to save, the installer, the install permission's page, the wallpaper picker) that no app on the
    phone can open says so in a line, instead of closing the settings.
  - `SettingsComponents.kt` — the shared Material 3 vocabulary (section header, grouped
    container, row, switch row, navigation row, segmented choice, banner, caption, screen
    shells, slider -- `PreferenceSlider`, which commits once at the end of a drag and shows what its `storedAs` says
    the write comes back as until the store reads it, and its row `SettingsSliderRow`, which hands a caller's `storedAs`
    on --, colour picker), and the menu's rules (decision 113): a row's long supporting line collapsed to
    three lines with "More"/"Less" (`SupportingLine`; an accent line and a group's caption stay whole), a swatch's
    `outline` border, a slider's value on one line, and a page entering from a quarter of its width to the right while
    it fades in, over `PAGE_ENTER_MILLIS` (220 ms), leaving at once.
  - `SettingsUiModel.kt` — the pure mapping between the two segmented choices
    (location source, seasonal palette) and the preference flags that back them, and
    the rule behind every switch whose effect depends on something it does not control
    (a switch reads on only when what it names really happens): *Live Weather* (`liveWeather`, `liveWeatherTap` -- on only while real
    weather can drive the scene), the switches that need another one (`moonPhases`,
    `dependentSwitch`, `thunderstorm`, `palms` -- drawn on World & scene's Trees page),
    the *Show X* switches at 0 % or at an amount the theme keeps none at (`amountSwitch`,
    `amountTap`) and, as a guard no street of the app reaches (every street has every kind,
    decision 102), on a street that has none of that kind at any amount (`StandingObjects`'
    `themeHas*`, `noneOnThisTheme`, `AmountTap.NoneOnThisTheme`), the home screen's decoration count (`decorationsOn`, which counts no palm) and the question a
    theme pick asks while the calendar chooses (`pickNeedsCalendarQuestion`). It also holds the
    Location row under GPS and Network (`deviceLocationRow`: working only while the phone gives the
    position, otherwise "GPS - tap to allow" and the tap to the permission dialog, PaperScrape's page
    or the location page; `afterLocationRequest` for the dialog's answer), the rows of the phone's position --
    `gpsNeedsPreciseLine` (GPS refused with only the approximate location allowed, the previous choice still in use),
    `devicePositionLine` and `positionAge` (how long ago the phone took the position: "just now", "N min ago", "N h ago"
    under 48 hours, "N days ago"; no age while the time is unknown), `updateLocationRow` (*Update location now*, only
    while GPS or Network works) and `updateWeatherLine` (*Update weather now*, under a Custom place with Live Weather
    on) --, the Hills' and Mountains' colours shown read-only as the snow under the winter palette (`winterLandscape`),
    *Shooting stars*, which reads on by `PaperRenderer.shootingStarsDrawn`'s rule (`shootingStars`), a holiday's
    summary on *Seasons & decorations* (`seasonSummary`: only what is on, two names at most), the weather controls that
    give way as soon as *Live Weather* reads on (`forecastOwnsTheWeatherControls`) and what the pages say
    in their place (`weatherPages`), and the key rows' lines (`apiKeyLine`).
    It also holds the questions the resets and "Replace with current" ask (`sceneResetMessage`,
    `decorationsResetMessage`, `galleryResetMessage`, `replaceWithCurrentQuestion`), the banner of World
    & scene and Seasons (`themeEditsBanner`), the bird colours' shares (`birdColorShares`), *Swipe
    scroll* and what scrolls (`swipeScroll`, `sceneScrolls`), and the rule that an amount slider locks
    with its stored switch, never at its own 0 % (`amountSliderEnabled`).
    The phone's location facts reach the screens through `DeviceLocationState.kt`
    (`rememberDeviceLocationAccess`, read again on every return to the front). No Compose and no
    Android imports, so all of it is unit-tested; the screens' use of it is pinned by reading
    their source.
  - `SceneCategorySections.kt` — the per-category and per-mountain-layer editors.
  - `ThemePreview.kt` — draws a theme's preview scene; see `engine/ThemePreviewScene.kt`.
  - `DateEntry.kt` — a day and month typed as digits, the calendars' dates (§7, *Continuous controls, and what is not
    one*).
  - `SliderDragState.kt` — the handover between a slider's value under the finger and the stored one, pure (§7, the
    same section).
  - `icons/` — the icons the settings draw beyond the core set: Material's paths copied (`filled/`, `outlined/`,
    `automirrored/`) and the app's own two, `Swallow.kt` and `Hills.kt` (§8, the libraries).
  - `SettingsInsets.kt` — how a settings destination is **sized**. Every destination is a
    full-screen `Dialog`, and with `usePlatformDefaultWidth = false` Compose measures the dialog's
    content against the *display* while the window manager sizes the window to the space between
    the system bars, so the bottom of every screen would be laid out outside the window and clipped.
    The content is therefore given the height of the area
    its window occupies: the activity's window less the insets the **activity** measures, passed down
    through `LocalSettingsTopInset`/`LocalSettingsBottomInset`. The scaffold inside reserves the
    dialog's *own* insets — zero exactly when the window already fits the bars — so a device whose
    dialog window is full-bleed instead is handled by the same code. The trailing spacer is a
    24 dp constant; the shells apply all of it, screens never set their own.
  - `theme/PaperScrapeTheme.kt` — the complete Material 3 colour scheme, light and dark.

---

## 3. Rendering pipeline

**OpenGL ES 2.0, on a per-engine render thread**, with the 2D `Canvas` path retained
as a fallback and for the settings preview. There is no external graphics library.

### The two backends

The scene renderers do not know which backend they are drawing into. They draw
onto `SceneCanvas`, an interface exposing the operation set they use — a transform
stack, rects, lines, circles, ovals, stroked arcs, filled sectors, closed shapes,
three explicit gradient forms, sprite blits, a sprite cut to a box and discs. Two
classes implement it:

| Implementation | Used by |
|---|---|
| `GlSceneTarget` | The wallpaper, normally. Turns each call into GPU geometry. |
| `CanvasSceneTarget` | The settings screen's live preview, which draws onto a Compose `Canvas` where there is no GL context; and the wallpaper itself when GL is given up on. |

The interface is deliberately no wider than what both backends can draw as one
picture. An interface admitting arbitrary `Path`s, clips or `Xfermode`s would be one
the GPU backend could not honour, and a call site could then compile while producing
a different picture on each backend; the cut sprite and the disc each have a test
holding the two backends to one picture.

**The one cut it admits is a box on a single sprite blit**:
`drawSpriteClipped` draws only the part of a sprite inside a box given in the sprite's own
coordinates, and nothing else is affected by it -- it is not clip state. It exists for the people at
the windows, who walk out of a window and into another instead of appearing and vanishing
(`WindowWalk`): a walker is drawn whole and at full strength, every layer of the figure cut by the
same box (the region masks are summed over the fixed layer, so a mask left uncut would add its colour
over the wall). Both backends draw it the same way: GL cuts the sprite's quad and its texture
rectangle in proportion (`SpriteClip`), a smaller quad from the same atlas entry in the same batch;
`Canvas` intersects its clip with the box for the one `drawBitmap`, between a `save` and a `restore`.
They differ only at the cut edge, by less than a pixel -- `Canvas` clips to whole device pixels, GL
multisamples the cut -- the difference the edges of circles and lines already have.
`ClippedSpriteAgreementTest` holds the two to one picture on the device (a window bust cut at five
places from each side, plain and mirrored -- twenty cuts: inside the box within 2 levels of the whole
bust on `Canvas` and 3 on GL, measured; outside it, nothing).

**And one operation each backend draws its own lightest way: a disc** (`drawDisc`). The small round dots the
scene draws by the hundred -- every falling snowflake, every point star, every Christmas bulb -- are a centre, a radius,
an opaque colour and an alpha. GL draws one quad of the atlas sampling `deco_bulb` (a white disc 8 units, 24 px, across,
filling its box) at the detail level the drawn diameter asks for, with `drawSprite`'s numbers and no transform of its own:
two triangles, 6 corners and 4 vertices written, where `drawCircle`'s fan is 24 corners or more. `Canvas` draws the
circle itself: a Canvas has no batch to fill, so on the settings preview, the Canvas goldens and the fallback every dot is
a circle. `DiscAgreementTest` holds the
two to one dot on the device: measured (on the BV6600, 2026-10-15/16), the same light within 1.6 % from 5 px of radius up (held to 3 %); below it, within
the medium-precision texture coordinates' reach, 13.5 % under the circle over a dot's phases at the smallest stars, 1.3 px
(held to 15 % over the phases and 22 % at one), and never more than 0.9 % brighter (held
to 3 % over the phases and 5 % at one, so a small disc drawn larger than it should fails); the centres within 0.16 px
(held to 0.25 px). It also checks that the snow, the stars, the Christmas lights and the villages' bulbs draw discs
and not one circle.

`Paint` is passed through rather than decomposed into arguments: reading `color`,
`alpha`, `style`, `strokeWidth` and `strokeCap` allocates nothing, and it left the
renderers' existing paint bookkeeping untouched. Paint *shaders* are the exception
— they cannot be read back — so the three gradient effects carry their stops as
arguments instead (`drawVerticalGradientRect`, `drawVerticalGradientShape`,
`drawRadialGlow`).

```
Android WallpaperService
        │
        └─ PaperEngine (inner class)
             │
             ├─ GlRenderThread  ── owns the EGL context and the loop
             │     │  ~30 fps, paced on the display's refresh ticks (see Frame pacing)
             │     │  (eglMakeCurrent when not current) → beginFrame → draw → endFrame → eglSwapBuffers
             │     │
             │     └─ renderScene(GlSceneTarget, deltaSeconds)
             │
             └─ Handler on the main Looper  ── fallback only, if EGL fails
                   lockCanvas → renderScene(CanvasSceneTarget, …) → unlockCanvasAndPost
```

Both loops call the same `renderScene`, so scene time advances identically on
either path and the two cannot drift apart in how they treat a late or a first
frame.

**The Canvas loop runs only on an engine that has fallen back to Canvas, has a surface, has no GL thread and is not
destroyed** (`GlLifecyclePolicy.canvasLoopMayRun`): every place that posts it asks, and `drawFrame` asks
again, with the surface valid, before `lockCanvas` -- without one it neither locks nor posts itself again. The case it
stops: a preview engine of the system picker, left open on a package the firmware had stopped, is created without a
surface when the package comes back and, with the screen on, is told it is visible; a loop on it would ask `lockCanvas`
ten times a second, an error each time and the main thread inside the call almost all the time, for as long as the
process lived. The GL thread's start takes a Canvas loop off the queue, and a fall-back
that arrives after `onDestroy` is ignored. The fall-back keeps the same renderer, so the events the render thread had not
taken yet (a setting, a forecast) are run by the engine before the first Canvas frame (`GlRenderThread.runWhatIsLeft`). **An engine without a surface does not count as on screen**
(`GlLifecyclePolicy.countsAsVisible`): it does not run the weather loop and it does not count among the visible
engines the memory policy reads.

```
             renderScene(target, deltaSeconds)
             │     ├─ DayPhaseCache.at(hour, sunrise, sunset, moonPhase) → DayPhase
             │     │     (SunPositionCalculator.compute when the hour or the sun moves)
             │     └─ PaperRenderer.draw(target, dayPhase, elapsedSeconds, deltaSeconds)
             │           ├─ syncObjectRendererWithTheme()
             │           ├─ drawSky            (vertical gradient)
             │           ├─ drawStars          (cached star list, 2-3 tile copies)
             │           ├─ drawCelestialBody  (radial glow + sprite blit,
             │           │                      bounded parallax offset)
             │           ├─ drawShootingStar   (atlas discs, while one crosses)
             │           ├─ drawClouds         (sprite blit)
             │           ├─ drawRainbow
             │           ├─ drawMountains      (SceneShape)
             │           ├─ drawBirds
             │           ├─ drawLake + decorations (sprite blit)
             │           ├─ drawLakeParasols   (the shore's, LakeParasols)
             │           ├─ drawHillLayers     (cached SceneShape + translate)
             │           ├─ drawPrecipitation  (GroundedPrecipitation.beginFrame: the far drops)
             │           ├─ SceneObjectRenderer.draw(canvas, GroundGeometry, ...)
             │           │     ├─ ground flowers and piles
             │           │     ├─ static objects, each over its visible tile range,
             │           │     │  the drops landing behind each drawn before it
             │           │     ├─ drawRoad
             │           │     ├─ people
             │           │     ├─ cars
             │           │     └─ the near row
             │           ├─ FireworkEffect + FireworkDrawer / SantaSleighEffect / HeadlessHorsemanEffect
             │           ├─ GroundedPrecipitation.endFrame / drawFallingLeaves
             │           └─ drawLightningFlash
```

### The GPU backend

`GlSceneTarget` turns `SceneCanvas` calls into triangles. The properties below are
load-bearing.

**The projection is pixels, not world units.** `Matrix.orthoM(0, width, height, 0)`
puts the origin at the top-left with Y increasing downwards — the space `Canvas`
works in. Every coordinate, sprite origin, depth constant and historical divisor in
the scene therefore keeps its existing value *and its existing meaning*. A
normalised world space would have required rescaling all of them, and a sprite
whose origin is only correct together with its scale convention is precisely what
such a rescaling gets silently wrong.

**One shader program, not two.** A flat fill is a textured quad sampling a 1×1
opaque white pixel. That collapses what would otherwise be two programs and two
vertex streams into one, so a batch is flushed only when the *texture* changes —
never because a solid shape sat between two sprites.

**Sprites are packed into a shared atlas, and the white pixel is packed into it
first.** With both in one texture, an entire scene object — its sprite parts and
its flat details alike — accumulates into a single batch, and so do consecutive
objects. Packing is what removes the batch breaks rather than reordering around
them, which matters because draw order *is* depth order here and cannot be
changed.

**The batch is drawn with an index** (`glDrawElements`, `GL_UNSIGNED_SHORT`): a point several triangles share -- the
corners of a quad, the centre and the rim of a circle's or a wedge's fan, every point of a shape (`drawShape`, a fan from
its first point: 3(n - 2) corners, n points written) -- is written once and named by its index. The triangles, their order
and their floats are the ones written corner by corner would be, so the picture is the same. `GlSceneTarget` counts the
corners (`drawnVertices`) and the vertices written (`writtenVertices`). The vertices stay client-side arrays: on the BV6600 a
buffer object rewritten at each flush costs the same, the driver's copy moving from `libGLESv2_mtk.so` to `libsrv_um.so` (a
profile, 2026-11-29).

**And a batch ends when it is full: 24 576 triangle corners** (`GlSceneTarget.MAX_VERTICES`, decision 70); the vertices
written are never more, and the indices stay within a short. A sprite
is 6 corners (4 vertices written), a fan of `drawCircle` 24 or more (eight slices at the least,
`CircleTable.MIN_SEGMENTS`; the slices plus two written), so what fills a frame is its circles: that is why the
snowflakes, the point stars and every Christmas light are discs (`drawDisc`) and every wreath a blit of the atlas
(`deco_wreath`), and why a drop of rain has square ends (`Paint.Cap.SQUARE`): one quad, 6 corners and 4 vertices written,
lengthened by half its width at each end along the line as the Canvas's square cap is, so the drop is as long as with
round ends, where a round end would add a fan at each end (54 corners a drop); full rain (240 drops, 1 440 corners) does
not fill a batch on its own. `drawLine` ends its quad at the two points for `BUTT` and `ROUND`, and adds the two fans for
`ROUND`. Christmas at night with everything on -- the people at their most, the distant houses, every building shut,
the near row below the road -- is one draw everywhere over the street and twelve moments at the tests' 360 x 800, and so
is it with the snow at 100 %, every star and the distant houses at 100 %; the most corners a frame takes there are printed
by `GlDrawCallTest` (the log line `GlDrawCallTest Christmas`). A circle is a segment every 3 px of the screen, so a larger
screen takes more. With the fireworks' finale over it, the stars at their most, the village at 100 %, the parked cars and the
street warmed up so the cars are on the road, Christmas at night with everything on takes at most 24 042 corners of the
24 576 at the BV6600's 720 x 1440, in one call; at 1080 x 2340 and 1440 x 3200 it reaches 25 170 and 25 980, and the frames past the
batch, 2 and 9 of 180, are drawn in two calls, the others in one; with the fireworks off, 22 746 and 23 556, one call in every
frame (a probe, the BV6600, 2026-12-26, the 6.1's seal). With the 2048 x 2048 page the same frames take 10 to 20 calls at 1080 x 2340 and 13 to 30 at
1440 x 3200: the drawings it has no room for (§9, item 11; decisions 70 and 170). The fireworks are atlas discs, four-point
shapes and fans from the atlas's white point for their glows, so they add no texture and no state change. `GlDrawCallTest` sweeps the street, because one frame does not see it, and holds the corners and the vertices written
of each primitive and of a crowded frame.

**A sprite is reduced, then cropped, then packed — and the order is the whole of it.**
`GlTextureCache` uploads only the texels that carry ink: the transparent border is cut off *after*
the halvings and before the atlas sees it, and the quad is built from the content rectangle rather
than the canvas so nothing moves on screen. It is what makes a region mask nearly free, and it
applies to every sprite.

Cropping the **PNG** instead would be cheaper still, because it would cut the decoded bytes too, and
it is not available: `SpriteDetailLevel.reduced` truncates, so a 117-wide canvas reduced twice is 29
texels of 4.0345 authored pixels each while a 96-wide crop of it is 24 texels of 4.0000 — the two
layers of one figure start together and drift apart across the sprite.
Cropping *after* the reduction has no step to match,
because the crop's texels **are** the canvas's texels; the only thing it changes is what the
bilinear tap reads just outside the ink, and there it reads the transparent texel
`GlTextureAtlas.PADDING` already puts between two entries.

`GlTextureCache` decides placement per sprite: into the atlas when it fits, into a
texture of its own when it does not. Callers get a handle and a UV rectangle either
way, so a standalone texture is just the `0..1` case. Large sprites are excluded on
purpose — a 1024-square entry would be a quarter of a square page and would push
out the small sprites that actually repeat per frame, while itself costing only one
batch break because it is drawn once. **No shipped sprite is large enough for that
gate**: the largest dimension in the set is `cloud_body`'s, well under it. It is kept as a
guard against a future sprite.

`AtlasPacker` holds the placement arithmetic, separately and without GL, for the
same reason `SceneTransform` is separate: a packing bug is silent. Two entries given
overlapping rectangles do not throw — one sprite renders with another's pixels inside
it, in whichever scene happens to draw that pair.

**It packs to a skyline, not to shelves.** A shelf packer keeps
one row open at a time, so it loses the tail of every row it closes and the slack
above every entry shorter than the tallest one beside it, and it never goes back for
either, so the atlas fills sooner and spills
sprites into standalone textures — a batch break per frame each, which is what the
atlas exists to prevent. The skyline is online, needs no sorting and no deferred
upload, and is quadratic in skyline segments in a call that already allocates a
bitmap and uploads it.
`AtlasPackerTest` replays a recorded insertion sequence so it cannot regress quietly.

Each entry carries a one-pixel transparent border so a bilinear sample near an edge
finds transparency rather than the neighbouring sprite. The border is uploaded, not
assumed: a freshly allocated texture's contents are undefined.

**Alpha is premultiplied throughout.** `BitmapFactory` decodes into premultiplied
`ARGB_8888` and `GLUtils.texImage2D` uploads those bytes unchanged, so the fragment
shader works in premultiplied space and the blend function is
`GL_ONE, GL_ONE_MINUS_SRC_ALPHA` rather than the more familiar `GL_SRC_ALPHA` pair.
The two halves of that pairing must move together; mixing the conventions is the
classic cause of dark fringes on every soft sprite edge.

**Tinting is the same operation as on `Canvas`, for an opaque tint.** The fragment shader computes
`vec4(tex.rgb * v_Color.rgb, tex.a) * v_Color.a`, which is what
`PorterDuffColorFilter(tint, MULTIPLY)` followed by `paint.alpha` produces. The GL path ignores the
tint's own alpha, which the Canvas filter multiplies in: a day/night blend of `SceneColour.blendArgb`
can come out at 254 between its ends, which `Canvas` then draws a level of 255 dimmer -- left so by the
maintainer's decision of 2026-10-25, `TintOpacityTest` holding that no more than that one level is lost. Baked-in
shading survives the tint here for the same reason it does there, and white remains
the identity tint. `TintFilterCache` is consequently used only by the `Canvas`
backend now — on the GPU the tint is four floats in a vertex.

**Transforms are applied on the CPU as vertices are emitted**, by `SceneTransform`,
rather than as a model-matrix uniform. A uniform would end the batch at every
`save()`, and the scene changes transform far more often than it changes texture.

**Sprite pixels are pulled, not pushed.** `SceneCanvas.drawSprite` takes a
`SpriteSource` rather than a decoded `Bitmap`, because the two backends need the
pixels at wildly different rates: the `Canvas` backend needs them for every blit,
the GPU backend once per sprite and detail level, and again after a memory trim or a
lost context. `GlTextureCache`
records each sprite's pixel dimensions at upload time, so a steady-state blit
resolves its size from the registry and never touches `SpriteCache` — which was
otherwise a synchronised lookup with an LRU touch, once per sprite per frame, to
recover a width and a height that had not changed since the first one.

Once a sprite is on the GPU the CPU copy is a duplicate, so the GPU backend calls
`SpriteSource.onSpriteUploaded`, which releases it from `SpriteCache`. Re-decoding
is always available — the same property that makes memory-pressure eviction safe —
so being wrong costs one decode -- which a second detail level of the same sprite
does cost. The `Canvas` backend never reports an upload,
because it holds no durable copy to justify releasing one.

**A sprite blit can be summed instead of laid over.** `SceneCanvas.drawSprite` carries an
`additive` flag, and it exists for one thing: a person is drawn as fixed art plus one weight mask
per colourable region, and the masks have to **add**. Two source-over layers split the pixel's
coverage between them, `a + b(1-a)` is not linear, and `SpriteDetailLevel` halves each layer
separately before upload — so they stop recomposing and the figure grows a halo at every edge,
measured at up to 63 levels of coverage out of 255. A sum is linear: halving and compositing
commute.

Both backends express it without a second blend state, and neither needs the shader to know what a
region is:

- **GL** already blends `GL_ONE, GL_ONE_MINUS_SRC_ALPHA`, so a contribution with zero outgoing alpha
  is simply added. The flag travels in the **sign of the vertex alpha** — `step` zeroes the output
  alpha, `abs` puts the scale back — which is two instructions and, crucially, **no state change**:
  the batch survives, the vertex format is unchanged, and a figure in five layers is still one
  `glDrawElements`. `glBlendFunc(GL_ONE, GL_ONE)` would have been the obvious way and would have
  ended the batch at every layer.
- **Canvas** uses `PorterDuff.Mode.ADD`, which sums alpha as well as colour. That would be wrong
  over a transparent destination and this scene has none: the sky is painted opaque under
  everything, so the destination alpha is already 1 and the sum saturates where it stands.

Because the colour is resolved by the *blend* rather than by the shader, the Canvas goldens go on
seeing the people exactly as the GPU draws them. Resolving it in the shader would have put every
Canvas check of a person on a backend it cannot run.

**A sprite cut to a box is a smaller quad, not a state** (`drawSpriteClipped`). The content
quad is computed as for a whole sprite, then cut to the box in the sprite's own coordinates -- before
the transform, where the quad and the box are both axis-aligned, so the cut is exact under the mirror
a walking person is drawn with -- and the texture rectangle is cut in the same proportion
(`SpriteClip`). A side the box does not cut keeps its coordinate and its texture coordinate to the
bit, so a box round the whole sprite draws the whole sprite. No uniform, no scissor and no blend state
change: the cut sprite is one more quad in the open batch (6 corners, 4 vertices written), and
`GlDrawCallTest` counts one draw call for a frame with somebody walking as for any other. A scissor
rectangle would have been the obvious way and would have ended the batch at every walker.
**`drawSprite` and `drawSpriteClipped` share no body**: the whole sprite is the call the frame makes
most, and routed through one function with the cut's arguments it grows past what ART inlines into --
the transform's scale, `useTexture` and `ensureRoom` become calls of their own on every sprite, 5 to
21 % more cycles on the sprite path on the BV6600's `perf` build (`simpleperf`).

**Fully transparent draws are skipped.** Under premultiplied blending a zero-alpha
primitive contributes exactly nothing, and the scene fades a lot of things through
zero: precipitation, leaves, star twinkle, the sleigh's edge fade.

Curves — circles, ovals, stroked arcs, filled sectors — are tessellated at a segment
count derived from their radius *in device pixels*, so a shape drawn inside a
`scale(1/3)` sprite transform is not tessellated as though it were three times
larger. The slices' cosines and sines come from `CircleTable`, built once with the
loop's own expression; a point two triangles share is mapped through the
transform and written once; and a hill column wholly off the surface is not emitted. Each is the
same float, or no sample, so the frame is the same frame.

Gradients are vertex colours. A two-stop ramp is linear, and so is interpolation
across a triangle, so the sky quad and the sun's glow fan reproduce their gradients
rather than approximating them. The hill highlight needed one extra step: it is
filled as vertical columns **split at the gradient's lower stop**, because a
triangle fan whose apex sat on the base line would carry the highlight down the
whole hill instead of letting it stop, turning a highlight on the top third into a
wash over all of it.

### Frame pacing and threading

Each engine owns a `GlRenderThread`. The loop draws about 30 frames a second, paced on the
display's own refresh ticks (below); until those have been measured it sleeps 33 ms less the
frame's own measured cost. All animation is driven by measured `deltaSeconds`, so positions
remain time-correct even when frames are late.

**The loop sleeps to the display's own clock.** A frame reaches the
screen on a refresh tick; on the BV6600 two ticks are 32-32.5 ms (the panel runs at 61.45 Hz by
SurfaceFlinger's own vsync model, while the platform reports 60), so a `33 ms - cost` sleep would
slide one tick late every few frames and leave that frame on screen for three ticks, ~49 ms.
`GlRenderThread` sleeps to the tick
`FramePacing` predicts from the grid `VsyncGrid` measures off `Choreographer` about once a second,
the same whole number of ticks apart every frame (two at 60 Hz, three at 90, four at 120); with no
fresh measurement it sleeps 33 ms less the frame's cost. On this panel that is about 30.7 frames a second.

**Each frame also says when it should be shown** (`FramePacing.presentAt`,
`eglPresentationTimeANDROID`), as the Android frame-pacing library does. Sleeping to the tick fixes
when a frame starts, not which refresh shows it: without a time SurfaceFlinger takes the frame for
the first refresh after it is queued, and on the BV6600 the GPU finishes it only 2-4 ms before that
refresh, so a frame a little slower than usual would wait a whole refresh more. The time asked for
is the tick after the next frame's tick, less a quarter period: the loop's next frame then runs
before SurfaceFlinger's call into the display's composer for this one rather than through it.
The price is latency, which a wallpaper that answers no touch cannot show. `FramePacing.presentAt`
has the measurements and what is not known about
them.

It deliberately does **not** free-run at the display's refresh rate. `eglSwapBuffers`
blocks on vsync, so an unpaced loop would render at 60, 90 or 120 Hz and do two to
four times the work for motion this slow.

**Counting the threads called `PaperScrapeGlThread` will give you two, and one of
them is not ours.** The process holds exactly one Java thread of that name — the loop
above — while `/proc/<pid>/task` shows two. The second is the GPU driver's own worker,
created the first time anything in the process touches EGL: on the BV6600 it runs PowerVR's
user-mode driver (`libsrv_um.so`) and `gralloc`, and
contains no `libart` frame at all. It wears our name because Linux gives a new thread
its creator's `comm` and the driver never renames it — in a process where the settings
UI initialises EGL first, the same thread appears as `RenderThread`. It works while
the wallpaper draws and **does not exist** while it is hidden. It
is not a leak, there is nothing to close, and a CPU figure for the render path should
be taken for the process rather than by thread name.

**Scene state is owned by the render thread.** A GL context belongs to one thread,
so drawing had to leave the main looper — which means preferences, theme changes,
weather snapshots and home-screen offsets now arrive from a different thread than
the one that reads them. The answer is `PaperEngine.onRenderThread { }`, which
queues the update as a runnable executed between two frames, rather than a lock
around the renderer: a lock would put every settings write in contention with the
frame loop. On the `Canvas` fallback the main looper owns the scene and the same
helper runs the update inline.

**Two more threads of ours, both daemons** (decisions 143 and 148), so a CPU figure taken for the process counts them
too: the stretches' builder at the lowest priority (raised to the drawing thread's for a street's first frame), the state
writer at the priority of the thread that first asks it to write:

- `PaperScrapeStretches`, one a process (`EndlessStreet.builder`), serving every endless street alive and not
  retired -- the wallpaper's, a system picker preview's -- held weakly, so a street dropped without `retire` goes with
  its renderer: builds the stretch each drawing thread asks for next -- its street, the masks of the houses before its
  places, the row below the road, its windows and people -- and hands the finished renderer back by one reference
  (`AtomicReferenceArray`); the drawing thread writes the number it wants and wakes it
  (`LockSupport.unpark`). A stretch needed and not ready is built on the drawing thread and counted
  (`misses`); the one the builder is building at that moment is waited for (`LockSupport.parkNanos`, nothing
  allocated), after the drawing thread has built the others. That happens only when a street starts: the
  first frame of the wallpaper or of a new theme asks for its stretches where it starts (`EndlessStreet.warm`),
  and its two stretches are built side by side, one on each thread, the builder at the drawing thread's priority until that
  first frame is drawn; neither builds the stretch the other is building. A street left for a new theme, or the street of an
  engine destroyed (`PaperRenderer.retireStreet`), is retired and asks for nothing more (`EndlessStreet.retire`), so the
  new one's stretches come first. It parks when nothing is asked.
- `PaperScrapeSceneState`, one a process (`SceneState`): writes the scene's seed and position to
  `files/scene_state.txt`, and the streets' buildings to `files/scene_streets.txt` (`SceneStreets`), when asked (every 30 s of the
  scene's time, when the wallpaper is hidden, when a new *Parallax strength* rescales the position, when the theme changes, and
  by the render thread's last act when its engine ends) and their text would change, off the drawing thread, each file written
  whole to a temporary one and renamed.

Two process-wide objects are multi-threaded as a result, because a
process can host two engines (the picker's preview and the live wallpaper) and
therefore two render threads: `SpriteCache` and `TintFilterCache` are synchronised.
The scene's hour is not shared: each engine reads its own, once a minute
(`PaperWallpaperService.sceneHourNow`, on the offset its sunrise and sunset were worked
out for). The cost is an uncontended monitor on a cache hit — the expensive
path is the decode, whenever a sprite is asked for and its bitmap is not held: on the
GPU path once per sprite and detail level (the bitmap is released after each upload),
again after a memory trim, a lost context or the settings screen's clearing of the
cache; never on a steady frame.

### EGL lifecycle

```
onSurfaceCreated   → thread starts → eglGetDisplay / eglInitialize / eglChooseConfig
                     → eglCreateContext (ES 2) → eglCreateWindowSurface → eglMakeCurrent
onSurfaceChanged   → glViewport + orthoM, then PaperRenderer.onSizeChanged
onVisibilityChanged→ the loop parks or resumes; context and textures are kept. It
                     parks with no deadline to speak of: every input wakes it
                     (`WakeLatch`)
onSurfaceDestroyed → the window surface is released, the context is kept
onDestroy          → full teardown; the thread exits on its own
EGL_CONTEXT_LOST   → every GL handle is forgotten *without* a GL call, then rebuilt
```

The config is chosen with 4× MSAA first and the same config without it as a
fallback. The scene draws circles, arcs and thin strokes that `Canvas` antialiases
analytically and GL does not, so MSAA is what keeps those edges comparable; a device
that cannot supply it still gets a wallpaper.

A failed frame first rebuilds the EGL state (`GlLifecyclePolicy`: only for a context that has drawn, and at most three times in a row -- the count is given back after 300 frames drawn and swapped since the last rebuild, `GlLifecyclePolicy.RebuildBudget`; a frame whose `eglSwapBuffers` failed does not count, and a context lost at the swap is a rebuild like any other, so a GPU that loses it at every swap reaches the end of the budget too); after that the thread reports once and parks, and the engine switches to
the `Canvas` loop for the rest of its life. The scene is untouched by that switch:
the same renderer keeps drawing, through the other backend.

Textures are derived data — every sprite can be decoded again from resources — so
memory pressure drops them too, costing a re-upload and never a missing sprite.
Because a texture can only be deleted by the thread whose context owns it,
`onTrimMemory` reaches each engine's render thread as a request it honours with its
context current, rather than acting directly. **An engine that is drawing keeps its
atlas** and gives back only the textures the atlas would not take
(`GlSceneTarget.trimTextures`, `MemoryPressurePolicy.gpuTrimFor`,
`GlTextureCache.clearStandalone`): the atlas is what its next frame draws from, and
dropping it would re-create the page at once for the white pixel and upload every
sprite again -- nothing given back, and a frame of 700 ms on the BV6600. **A hidden
engine gives back everything, the white pixel included, packed back only when the next
frame is prepared** (`GlSceneTarget.trimTexturesWhileHidden`): packing even that one
texel re-creates the whole page, which would give back nothing; owed to the next
frame, a trim at screen-off gives back the page's memory, 32 MB (16 where it is square).

### Sprite memory

| | |
|---|---|
| Whole sprite set, decoded | printed on every build by `SpriteGeometryTest` (`decodedByteBudget: … B of …`), and by `python -m paperscrape_assets inventory` |
| Atlas texture | 2048 x 4096 RGBA = 32 MiB, or 2048² = 16 MiB where the device takes no more (§9, item 11), one page, allocated when the context is created and the white pixel is packed into it (`GlSceneTarget.onContextCreated`); a trim while the wallpaper is hidden gives it back, and the next frame allocates it again |
| CPU bitmaps retained by the wallpaper | none, once uploaded. The settings screen's cards decode into the same `SpriteCache` in this process, and the screen clears it when it stops (`SettingsActivity.onStop`, unless an engine draws with `Canvas`) |

The atlas is an addition to the sprite budget, not a rearrangement of it: the page costs
its memory however little of it a scene fills (§9, item 11). What the set uploads and
decodes is printed by `SpriteDrawScaleTest.uploadedTexelBudget` and
`SpriteGeometryTest.decodedByteBudget`. On the heap side it is a reduction — decoded
bitmaps are released once uploaded — and heap is what makes a process a preferred
low-memory-killer victim.

### Allocation on the frame path

**A steady frame allocates nothing**, and a test holds it to that: `FrameAllocationTest`
draws every built-in theme (each at one hour, by day or by night), the busiest lake, rain, snow, a storm
driven by Live Weather, the sleigh and the fireworks through the real renderer, and
ART counts what the drawing thread allocates over 150 frames after a warm-up past the
traffic's arrival — zero, except an object when the sleigh throws a gift (an event, about one a second while the
sleigh flies, not a frame). The fireworks are held to zero, their finale at its fullest included: their bursts and
pieces live in fixed arrays (`FireworkEffect`). Its positive control shows
the counter counts on the device running it.

Five patterns account for nearly all of the allocations that have been removed:

- **Constant data built inside a draw function.** `intArrayOf`/`floatArrayOf`
  literals and `arrayOf(a to b, …)` tables read as declarations but are
  constructed on every call. They belong in a field or the companion object.
- **Tuples as return values.** A `Pair<Float, Float>` boxes both floats. Two
  fields and a boolean say the same thing for free.
- **Platform conveniences.** `Calendar.getInstance()` and `TimeZone.getDefault()`
  both allocate, the latter returning a defensive clone; a value that changes once
  a minute does not need either on a 30 Hz path. `Paint.setAlpha` on Android 10 is
  the same trap, and `setAlphaWithoutAllocating` its answer.
- **A result rebuilt although its inputs did not change**: the crowd, rebuilt
  and re-sorted every frame for the same four groups (`PedestrianPopulation.presentMask`
  now says when it has to be); the day phase, recomputed every frame for an hour that
  changes once a minute (`DayPhaseCache`); a per-frame value object where one instance
  rewritten in place does (`GroundGeometry`).
- **Boxing through an interface**: a `Float?` crossing an API every frame
  (the cloud cover is `NaN` for "none" instead), and a Kotlin function type called with
  `Float`s, which is a generic `Function4` and boxes all four (`SantaSleighEffect.SleighBlit` and
  `FireworkEffect.LaunchWatcher` are `fun interface`s with primitive parameters).

Related but separate: `TintFilterCache` and `SpriteCacheIndex` exist for the same
reason at a different scale — see the sprite blitting and asset sections.

### What is kept from one frame to the next, and when it is worked out again

A value the frame would work out the same every time is worked out once and kept; each keeps the inputs it depends on,
or is dropped by whatever changes them, and a test fails when it is not worked out again. None changes a pixel: what is
kept is what the frame would have worked out -- the same floats, colours and atlas entries, bit for bit -- or, for the
context, the state the call would have left.

| Kept | Worked out again when | Held by |
|---|---|---|
| `GlRenderThread.currentOnSurface`: the context is current on the surface, so a frame does not call `eglMakeCurrent` again (on the PowerVR driver the call re-reads the drawable every frame) | the surface is destroyed or replaced or takes a new size, the context released or lost, a swap fails (the next frame makes it current as before, and a failing call reaches the rebuild) | `EglCurrentOnSurfaceTest` |
| `SceneTransform.uniformScale()`'s answer, read by every sprite, disc and circle | `scale`, `rotate`/`rotateBy`, `restore`, `reset` write the matrix's linear part; `translate` and `save` do not | `TransformScaleKeptTest` |
| `GlSceneTarget.drawDisc`'s atlas entry for its level | another drawing, another level, or `GlTextureCache.generation` moved (an entry taken away or numbered again: `clear`, `clearStandalone`, `invalidate`) | `DiscEntryKeptTest` |
| `StarField`'s turn of each paper star as its cosine and sine (`turnCos`, `turnSin`), passed to `SceneCanvas.rotate(degrees, cos, sin)`, whose degrees, which the Canvas turns by, are `turnOf`'s | the pool is laid out again: a new screen size or a new sky (a theme or a random theme, `theme.starSky`) | `StarTurnTest` |
| `DistantVillage`'s colours (the two walls, glass, roofs, doors, the snow on the roofs, the lit windows' alpha) | the mountain's colour, the night, the snow or one of the two wall colours changes (`palette` compares all five; the wall colours are the houses' pairs or the village's own, decision 135) | `VillagePaletteTest` |
| `PaperMountain.FOLD_SINES`, the fold's bow at each step | never: a constant of the drawing | `PaperMountainFoldTest` |
| `EndlessStreet`'s ring of four stretch renderers (decisions 143, 145 and 154): each stretch's street, row below the road, masks, windows and dice slots, built once on the stretches' thread; the ones off the screen move their doorways and bar tables on with every frame (`keptOffScreen`) | the slot is taken by a stretch four or more away, and the renderer leaves the ones built ahead (`ready`) too, so it comes back built again and takes the hour at its first frame; or the theme, its street or the saved themes' generation changes (a new `EndlessStreet`, the old one `retire`d); a new customization is handed to every renderer of the ring as it is, and a rebuilt list hands each tower alternative's doorway on (`rebuildStaticRuntimes`) | `EndlessFirstStretchesTest`, `FrameAllocationTest`, `BuildingDiceTest`, `EndlessOffScreenDoorwaysTest`, `EndlessJumpBackDoorwaysTest`, `RebuiltListDoorwaysTest` |
| `PaperRenderer`'s four hills' skylines, by stretch number (`endlessHillPath`: 128 samples into a shape made once) | a stretch not among the four shows, the screen's size, the hill's height or the crest's variation changes | `SceneShapeFanContractTest`, `TowerSkylineTest` |

Within a frame, the wheels of one vehicle share the cosine and the sine of their turn (`SceneObjectRenderer.drawWheel`),
and a paint coloured afresh before each shape takes its colour and alpha in one call (`setColourWithAlpha`).

### Sprite blitting

Every sprite goes through `SpriteBlitter`: `draw` (baked-in colours), `drawTinted` and
`drawTintedAdded` (summed, the people's region masks) over one private `blit`, and `drawClipped`,
which puts a box through the same oversample for a sprite of which only a part is drawn (a person
walking out of a window); and `drawDisc`, the small round dots, which names their drawing
(`deco_bulb`) for `SceneCanvas.drawDisc`.
The tint colour and the alpha are passed explicitly on every blit rather than left
as paint state, so no blit inherits either from whatever was drawn before it. How
they are applied is the backend's business: `CanvasSceneTarget` builds a
`PorterDuffColorFilter`, `GlSceneTarget` puts the same numbers in the vertex colour (the tint's
alpha aside, which it ignores: see "Tinting is the same operation as on `Canvas`, for an opaque tint").
`draw` is `drawTinted` with white, the `MULTIPLY` identity.

Two scale conventions coexist. Each sprite's convention is declared in its
own metadata (`scale` in `tools/assets/sources/sprites.json`, and `validate`
compares it with every call site it can resolve), but the draw path does not
read that file: the caller names the convention, as a `SpriteScale` argument:

| `SpriteScale` | Meaning | Used by |
|---|---|---|
| `SCENE_UNITS` | Sprite is authored at `SPRITE_PIXELS_PER_UNIT = 3` times its on-screen size; the blitter applies `canvas.scale(1/3)` and pre-multiplies the origin. | Every scene object, plus clouds, stars, the rainbow, the lightning bolt, the sleigh and the lake decorations. |
| `CANVAS_PIXELS` | Sprite is authored at literal on-screen pixel size and blitted straight through, at whatever scale the caller's own `canvas.scale()` established. | Sun disc, sunburst, moon phases, birds. |

Passing the wrong one is a silent 3× size error, which is why it is spelled out
at the call site rather than implied by a function name. It is silent in the other
direction too: because nothing in a PNG records its convention, **replacing an
asset can change what an unchanged call site means**. The sky sprites therefore do
not carry their origin and scale as
literals — `PaperRenderer` declares both per sprite in named constants that
`SkySpriteAnchoringTest` checks against the PNG headers on disk, so the three
numbers that are only correct together are pinned from both ends.

`SceneObjectRenderer` draws in one convention only, so it binds `SCENE_UNITS`
once in its thin `drawSprite`/`drawTintedSprite`/`drawSpriteFaded` wrappers instead of repeating
it at every call site. `PaperRenderer` is the only class that mixes conventions, so it has no
wrappers at all: each of its calls names its own scale.

Tinting uses `PorterDuffColorFilter` in `MULTIPLY` mode (not `SRC_IN`), so
baked-in shading in a sprite survives the runtime tint. Trade-off: the rendered
colour is a few percent darker than the exact configured hex wherever shading
sits.

Filters come from `TintFilterCache`, not from a fresh allocation per blit. The
cache is bounded at 64 entries with exact LRU eviction via `IntLruSlots`, an
allocation-free `Int`-keyed slot allocator. The bound matters because tint
colours are day/night blends rather than fixed palette values, so new colours
can keep arriving indefinitely; the hit rate is nonetheless high because
`dayBlend` is pinned at exactly `0f` or `1f` for most of the cycle and its
quantised 8-bit result changes only every few hundred frames even during the
dawn and dusk ramps.

Static objects are culled by `isHorizontallyVisible(x, halfWidth, screenWidth)`
against the real viewport width and the object's own scaled extent
(`MAX_OBJECT_HALF_WIDTH_UNITS`, measured from the widest sprite blit and
procedural primitive, with headroom).

### Tile enumeration

The scene tiles horizontally with period `tileWidth = screenWidth * 2`, so every
static object exists at `x + k * tileWidth` for integer `k` and each copy that
intersects the viewport must be drawn or the wrap seam shows a gap.

`draw()` computes the object's `effectiveScale`, `halfWidth` and `groundY` once —
they are properties of the object, not of the copy — and then walks the half-open
range `firstVisibleTileOffset until tileOffsetLimit`:

| Bound | Value |
|---|---|
| `firstVisibleTileOffset(x, halfWidth, tileWidth)` | `floor((-halfWidth - x) / tileWidth)` |
| `tileOffsetLimit(x, halfWidth, tileWidth, screenWidth)` | `floor((screenWidth + halfWidth - x) / tileWidth) + 1` |

`floor` rather than `ceil` on the first bound is the safety property: the exact
first visible index is the `ceil`, so taking the `floor` can start one tile early
but never one tile late. An early start costs one rejected iteration; a late start
would drop a copy and pop at a screen edge, and float rounding at an exact tile
boundary can move the quotient either way. The limit is inclusive at the right
edge to match `isHorizontallyVisible`'s own `<=`; if the two disagreed, a copy the
predicate calls visible would never be offered to it.

Both bounds are **pure companion functions rather than a loop condition inside
`draw()`**, which needs a `Canvas`. Logic written as a condition there can only be
tested by reimplementing it in the test, where a mutation of the original survives.
`isHorizontallyVisible` still
decides each copy; the range only bounds which copies are offered to it.

Each copy's x is recomputed as `x + tileIndex * tileWidth` rather than accumulated.

**On the wallpaper each copy is a stretch of its own** (decision 143): the scene's renderer draws through
`drawEndless`, which asks `EndlessStreet.prepare` for the stretches the screen can show this frame (`firstOnScreen` to
`lastOnScreen`, on the same `floor` bounds, at most the ring's four) and the renderer of each; every renderer then draws
its own objects at its own copy, the stretches' objects merged in depth order, so the street, the row below the road
and the meadow of each stretch stand at `copy * tileWidth`. `drawEndless` hands every stretch's renderer of the ring, on
the screen or kept off it, the scene's rain and snow (`rainingNow`, `snowingNow`, decision 153), and moves on the hours of
the ones kept off the screen (`EndlessStreet.keptOffScreen`, `endlessKeepHours`, decision 154). The scene's renderer, made
with `streetDrawnByStretches` (decision 143), builds no street of its own: it draws the road, the people and the cars and
lends the stretches its dice. The system picker's preview and the goldens draw the same way.

In practice the range holds fewer than two tiles on average and never more than 3.
`draw()` guards `tileWidth <= 0f` and falls back to a single copy. On the wallpaper `EndlessStreet.prepare` lays out no
stretch and `drawPeople` returns while `tileWidth` is 0 or less, and `drawParkedCars` while it is not above 0, NaN
included (`ParkedCarsUnsizedSurfaceTest`). That guard is a correctness condition rather than padding: the bounds divide
by `tileWidth`, and zero is a reachable value — `tileWidth` is `screenWidth * 2f` and `screenWidth` comes from
`holder.surfaceFrame`, which is 0 until the surface has been sized. `PaperRenderer`'s placeholder `GroundGeometry`
carries `tileWidth = 0f` for the same reason, so the placeholder and an unsized surface are one state under one
condition; a positive but meaningless period such as `1f` would pass the guard and produce a range of roughly
`screenWidth + 2 * halfWidth` entries per object.

### The sky layer: one tiled pattern and one singleton

When `scrollBackground` is on, the sky drifts sideways with the rest of the
scene, and it holds two things whose tiling natures are opposite. Treating them
as one — a single wrapped translate applied to both, with one copy drawn — would make
the sun, moon and stars leave the screen periodically, so the layer
has two paths.

**The star field is a tiled pattern.** `StarField` lays its stars out across `[0, screenWidth)`, so its period is exactly
one screen width -- not the `screenWidth * 2` the ground layers use. It is drawn over the half-open range
`firstStarTileOffset until starTileOffsetLimit`, the same shape as the static objects above:

| Bound | Value |
|---|---|
| `firstStarTileOffset(shift, tileWidth, left, right)` | `floor((-shift - tileWidth - right) / tileWidth) + 1` |
| `starTileOffsetLimit(shift, tileWidth, viewport, left, right)` | `ceil((viewport + left - shift) / tileWidth)` |

`left` and `right` are how far the largest star reaches either side of its own x, `StarField.reachPx` (a cross of 9.2
units of a 720-px screen and a pixel for its soft edge), derived from what the layout deals, so a star crossing a seam is
drawn whole on both sides.

**The sun and moon are single objects**, so neither a wrap nor a tiling is
correct for them: a wrap makes the body vanish and reappear once per period, and
a tiling puts a second sun on screen at the seam. `celestialParallaxOffset`
gives them a bounded, non-cyclic offset instead, applied as a value rather than
as a canvas translate so that the bound can be expressed against the body's own
rest position:

```
restCx    = margin + celestialX * (screenWidth - 2 * margin)
slackLeft = restCx - radius
travel    = min(2 * parallax * screenWidth, slackLeft)
sway      = (1 - cos(2π * parallax * continuousScrollAccum)) / 2   // 0..1
offsetX   = -((sway + homeScreenOffset) / 2) * travel
```

`slackLeft` is a measured distance, not a safety margin: the keep-out band the
rest position uses (`CELESTIAL_MARGIN_FRACTION`, 0.12) is wider than the disc
radius (`CELESTIAL_RADIUS_FRACTION * 2`, 0.11), so there is always a computable
gap to the left edge and the body is allowed exactly that gap and no more.

The two inputs are combined as a mean because they have different natures.
`homeScreenOffset` is already bounded to `0..1` by the `onOffsetsChanged`
contract, so it is used linearly. `continuousScrollAccum` grows without bound by
design, and any bounded function of an unbounded input is either saturating —
which would pin the body in place — or periodic. A cosine of the background's own
wrap phase is periodic *and* smooth: zero, with zero slope, at phase 0 and again
at phase 1, so the body crosses the seam the star field wraps at with no step in
position or velocity.

The bound costs parallax where the geometry has none to give: below `celestialX ≈
0.38` at `parallaxStrength` 1, the slack runs out before the full parallax does
and the body moves less than an unbounded offset would. Above it, a full swipe
moves the body as far as an unbounded offset would.

All three functions are pure and live in `PaperRenderer`'s companion, for the same
reason the tile bounds do. With `scrollBackground` off, `drawCelestialBody` takes
its default `offsetX = 0f` and the star field is drawn once, untranslated.

### Depth model

`SceneSpace` is the single source of truth for the ground plane, the
perspective, the road, the pavement and the size of every category. It is pure
Kotlin with no Android types, so every relation in it is unit-tested directly.

```
finalScale = variantScale        // metres -> local units, from the size table
           x sizeVariation       // per-candidate jitter around 1.0
           x perspectiveScale(y) // how far away that ground point is
           x sceneScale(height)  // viewport height / 2400 px reference

groundYFraction(depth) = lerp(0.624, 0.710, depth)
perspectiveScaleAt(y)  = (y - 0.575) / (0.766 - 0.575)      // 1.0 at the reference line
```

The ground stands 0.08 of the screen high, every line of it lifted alike, so the ratios and every size are the
projection's own; under the road the **near row** stands on lines of its own, on several levels: each object's feet
from `NEAR_ROW_FEET_TOP_Y_FRACTION` (0.838, depth 0) to `NEAR_ROW_FEET_BOTTOM_Y_FRACTION` (0.922, depth 1) by its own
depth in the street (`SceneSpace.nearRowFeetYFraction`), and its size that of its line (`SceneSpace.nearRowSizeAt`,
linear from `NEAR_ROW_SIZE_TOP`, 0.48 of the reference size, to `NEAR_ROW_SIZE_BOTTOM`, 0.74, held at both past them;
`SceneObjectRenderer.nearScaleFor`), the meadow's flowers, leaves, pumpkins and piles below the road at the size of the
line each stands on. It is planned once from the layout (`SceneObjectCatalog.nearRowOf`) **at one size,
`SceneSpace.NEAR_ROW_PLAN_SIZE` (0.72)**, whatever line each object is drawn on, so the same objects and buildings
stand there on every line: the street's houses, trees, parasols and decorations once, a third of a tile
on (`NEAR_ROW_SHIFT`), a house that one nearer in the street covers by more than half of the narrower left out, two of its
places among its houses -- the two standing nearest half a tile apart (`nearPlaces`) --, in their order once moved, where
the dice rolls the seven buildings and its houses' shapes, the street's and the near row's slots one population
(`BuildingDice`: never one on the screen in either row), each place's front kept clear of what stands in front of it. It is drawn after the cars, its meadow first and its pavement's
people last, a crowd of their own (`SceneObjectRenderer.Pavement`); the gallery card does not draw it.

Apparent size is proportional to the distance below the horizon, which is what a
flat ground plane seen from a fixed viewpoint does. Static objects, both traffic
lanes, both pavement rows and every vehicle and pedestrian of the street read the same
function, so their relative sizes and speeds follow from their ground lines with
nothing kept in step by hand; the near row and its pavement below the road stand at sizes of their own (above).

**The weather is sized the same way the buildings are.** Rain (a line with square ends,
on both backends), snow and the lightning bolt declare a size in metres and convert it with
`SceneSpace.pixelsPerMetre`, exactly as every category in the size table does: a size in
metres is checkable against a child, a head and the skyline, where a pixel count answers to nothing.

**A consequence of the metric.** A metre is
`45 x screenHeight / 2400` pixels, so *the viewport always shows the same 53.3 m of
world*, however tall it is. A fixed particle count is therefore already a fixed
density per square metre on every device: particle **size** has to scale with the
screen, particle **count** does not.

**The people behind glass take the size table's head, and the glass is fitted to it.** A driver
and a passenger are scaled so their head is the table's head (`OCCUPANT_HEAD_METRES`) at 97 %
(`OCCUPANT_SEATED_FIT`) and then at 90 % (`VehicleShapeTable.SEATED_SHARE`, decision 122), in the vehicle's own units (`CAR_OCCUPANT_SCALE`, `FIRE_TRUCK_OCCUPANT_SCALE`):
the pane was sized to fit the head, never the head to fit the pane. The
occupant scales are quotients of the table's head and those two shares rather than tuned values, so a
future complaint about occupant size moves the glass, the artwork or the maintainer's share, not a constant of its own.

**Four bodies, one metre-per-unit.** `CarShell` carries a compact, a saloon, an estate and the bus, every number read off
`VehicleShapeTable` (written by the vehicles' generator), and a plain car picks one from its own immutable identity (`laneYFraction`, `startDelaySeconds`),
resolved **once** in `CarRuntime`'s constructor, so nothing per-frame can reach the choice.
A taxi is always the compact and a police
car always the saloon, so their roof accessories and liveries are drawn to one roof and one door
line each.

**That identity has exactly ten values, so everything derived from it is a table.** The two
fields are a lane constant (one of two) and a point on an arithmetic progression (one of
`CAR_SLOTS_PER_LANE`), the same ten in every theme the app ships. So a hash of them is not sampling
a distribution -- it would deal one fixed hand, once, forever.

`SceneObjectCatalog.candidateIndexOf` recovers that index by inverting the expression the candidate
was generated from, and `CarShell` and `SeatedOccupants` deal from it: the body 3/3/3 and the bus in the near lane's first slot, the driver's
family 5/5, the passenger's over the other three, both tones 4/3/3, and each seat's outfit from a deal of
five of its own (`DRIVER_OUTFIT`, `PASSENGER_OUTFIT`); the bus's passengers read the same deals seat by seat. Each deal is as even as ten items allow and is ordered so no lane repeats a
value at consecutive queue positions. The stability contract is unchanged -- these are still pure
functions of the vehicle's own immutable fields, resolved outside any per-frame path.

The cars stand 46.6 units and the bus 61, so `SceneSpace` governs the family by a
**metre-per-unit** (`CAR_UNIT_METRES`, 1.51/50) rather than by a height: each body's
metres are that constant times its own units, `CAR_BASE_SCALE` stays a single number, and one local
unit is the same on-screen pixel on all four. The cabin's sill, belt, seats and occupant scale are shared by
all four, and the three cars share their glass top and roof too; the bus's glass and roof stand higher. An occupant is therefore exactly
the same size in every car.

**The seat pitch is derived, and an occupant is mirrored.** Two things about
`drawSeatedOccupant` are load-bearing and neither is obvious from the call site.

The **pitch** (`CAR_PASSENGER_X_UNITS - CAR_HEAD_X_UNITS`, the full-size 21.5 at 90 %, 19.35) is derived from the widest seated
head **converted into the car's units** — one bust unit is `CAR_OCCUPANT_SCALE` of a car unit.
`CarShell.seatOffsetXUnits` then moves *the pair*, never one seat, so the pitch
cannot change by moving a body's occupants: each body moves the pair by its own `seatOffsetXUnits` from
`VehicleShapeTable` (the compact 2, the estate 1, the saloon and the bus 0).

The **mirror** is a constant `scale(-scale, scale)` on the bust alone, inside `drawCar`'s own
`scale(dir, 1)`. Direction of travel is already handled by the outer transform — the busts turn
with the car and the driver is always at the leading seat — so this is not about direction. It is
about the artwork's own sense: the three-quarter seated family faces +x, which is the vehicle's
rear. Mirroring about the *anchor* rather than the canvas centre is what keeps the eye axis where
the seat put it.

**Draw order is depth order for people and traffic too.** The street's `drawPeople` runs *before* the
vehicle loop, and the near pavement's after it, with the near row. Every pavement row of the street including its jitter is above 0.739 of screen height and every
lane is at 0.754 or 0.782 -- `SceneObjectCatalog` snaps persisted lanes onto those two -- so a
walking figure of the street is always the farther object. A car's identity -- its colour coin, and the frozen
selection of `legacyKeepCar`, the repair's proof of authorship -- reads its lane as one of two fixed heights, 0.862 and
0.834 (`SceneObjectCatalog.identityLaneOf`), whatever height the lanes are drawn at: moving the lanes moves where the
cars drive, not which car is which.

A category's base scale is **derived**, not authored: each declares the real
height it should read as and the local-unit height its own drawing occupies
(`SceneSpace.SceneVariant`, plus the vehicle and person constants beside it).
That derivation is necessary because the sprites are authored at incompatible
internal scales -- roughly 13 units per metre for a shop front against 46 for a
person -- which no single global multiplier can correct. Which convention a given sprite is
authored in is declared per sprite in `tools/assets/sources/sprites.json` and re-derived by
`validate`, so the table is the manifest rather than a document.

`SceneObjectRenderer.variantFor` resolves which drawing a static object is
(small or large house; tower; or a place among the houses, in the restaurant's, the school's or the bar's row of the size table) once, and both the size and the
dispatch come from that one answer. A house takes its family from the silhouette it was
dealt (`SilhouetteDeal`), and on the wallpaper the dice's shape within it; towers and shops choose by depth rather than by a position hash, so towers sit on the skyline and shop fronts among the houses. The colour pair follows the same answer: a tower wears the Buildings colours, and a building among the houses -- which of the seven stands in a place is the dice's, `BuildingDice` -- its group's: the Shops colours for the restaurant, the bar and the shop, the Public buildings colours for the school, the two stations and the hospital; so a building cannot be drawn as one and coloured as the other.

**The variant chooses a family, not a picture.** All six dispatch to one
`drawNeighbourhoodBuilding`, which builds the silhouette the building was dealt (from its position, for one nobody dealt): the
two houses stack a ground floor, none-to-two storeys and a roof, so two neighbours carry two
silhouettes, the tower deals a crown onto its body, and each of the seven buildings among the houses picks one cut-out figure, drawn at its place's scale (every piece of the neighbourhood is drawn at one and the same metre a unit, 0.0854 m). A family's
`unitsTall` is therefore a **reference** height that the deals vary around rather than a drawn
extent — `BuildingHeightDeclarationTest` measures by how much.

The road's own edges are derived from the lane span of the theme's **whole** car
list, computed once at construction, never from the density-filtered runtime
list. Feeding it the filtered list would make the road's width a function of the Cars
density slider. A degenerate span -- every car on one lane fraction, which is
what an old custom theme can carry -- falls back to the canonical lane spacing.

`GroundGeometry` carries only the horizontal state -- `shiftXWrapped`, `tileWidth` and
`scrollTileBias`, how many whole tiles the wrap removed; the vertical ground plane is
`SceneSpace`'s alone.

**Outside the ground projection, deliberately.** The lake sits at and above the
horizon where `perspectiveScaleAt` is at or near zero, so it has its own metric
(21 px per metre) whose only job is keeping its inhabitants right relative to
each other. Birds, fireworks and the celestial bodies are composed
for legibility and read neither. The sleigh flies where the sky puts it, but its
size is the projection's: Santa is 1.3 times an adult on the street's nearer pavement row
(`SantaSleighScale`).

**The surface is a mirror of the sky, which makes it the one part of the
scene that reads a value the sky computed.** `drawSky` keeps the weathered
horizon colour and `drawCelestialBody` keeps whether a body was drawn, which one
and where; `drawLake` runs later in the same single-threaded pass and uses all
four to build the band's gradient, the reflected glow and the light's path. That
is a value handed forward inside one frame, not shared state — nothing outside
`draw` reads it, and nothing writes it twice.

Three consequences worth knowing before touching this code. The band's **top edge
is flat and must stay flat**, because the mountains anchor to its nominal top Y
and a jittered edge opens a sliver of bare sky at some x; the distinction against
the sky is made by a struck waterline whose colour is derived per frame instead.
The reflected glow's **centre sits one radius below the waterline**, because
`SceneCanvas` has no clip and a glow centred on the line spills its upper half
into the sky above the shore. And only the **tile copies that reach the screen**
are drawn: `lakeWrapped` is in `(-screenWidth, 0]`, so the copy at `-1` never
does.

### One pass over the water, and the three reference points it has to reconcile

Everything that sits on the lake is placed into one set of slots and then drawn
**far to near**, ordered by `LakeLanes.orderByDepth` on a single key: boats, dolphins
and waves alike, so a wave crossing the near edge is painted over a farther hull
and behind a nearer one, and a leaping dolphin recedes as it rises.

The slot arrays are fields on `PaperRenderer`, sized `LANE_COUNT + WAVE_POOL`,
because this is a draw path and a per-frame list would be a per-frame
allocation. `lakeItemIsWave` and `lakeItemScale` are there for the waves:
boats and dolphins are drawn at their category's fixed scale, a wave carries its
own.

**The part that needs care is the key.** The three categories do not measure
depth from the same place:

| kind | placed from | its key: where its drawing meets the water (`LakeLanes.visibleWaterline`) |
|---|---|---|
| sailboat | its placement point | **25 boat units below** it — `drawSailboat` hangs the hull 8 units down and 17 tall |
| dolphin | its lane | in the air, its belly: the lane less the climb, plus 29 of its own units; under water the lane, where its splash stands |
| wave | its base | the base itself |

`orderByDepth` sorts on that one key, so every kind is compared where its own drawing meets the
water, at its own scale. The climb only ever moves a dolphin backwards, and boats among themselves
keep the order their placement points give them. `LakeLanesTest` and
`LakeWaterlineOrderTest` carry the property as arithmetic and as a real frame rather than a golden.

**The crests themselves** (decision 125). Thirty in five rows (`WaveCrests`), 6 to 30 by the weather, each in its own
cell of its row, growing, bobbing and sinking over its life; none under a clear sky or in snow. Each crest is two blits,
body then foam, both tinted per frame by `WaveTint` from the water under them, squashed to how far it has risen; no
primitives and no allocation are added.

---

## 4. Scene management

### Candidate model

A theme does not contain objects; it contains **candidate slots**.
`SceneObjectCatalog` generates exactly `CANDIDATES_PER_CATEGORY = 10` slots for
each structural category, and the same for each seasonal decoration category.
Each candidate has a stable `tileFractionX`, `depthFraction` and `scale`,
derived from a fixed seed so the same theme always produces the same layout.

`SceneCustomization` then decides, per category, which candidates actually
render (`keepCandidate`, via a stable per-slot hash), at what density, and in
which colours. Density therefore thins a fixed candidate set rather than
generating a variable one.

**Every street has every category** (`SceneObjectCatalog.layoutFor`, decision 102): a built-in street as
planned; a saved or imported one given what it lacks by `withEveryCategory` -- from the built-in it was saved from
(`builtInSourceOf`: its seasonal decorations, or its places) or from its own seed by the built-in streets' rules, an added
place moved where its front is clear (`separateShopFrontages`) and an added house or parasol kept off a front (`clearOf`);
a random street the same, its trees first (`withTrees`). A save keeps every candidate (`snapshotEntry`). What a random
street was born without starts off (`offWhereBornWithout`, over `RandomSceneGenerator.born`, which reads no colour), and
settings written before this read as the scene they drew (`readAsDrawnBefore`, over `streetDrawnBefore`), so nothing
appears by itself but what decision 97 gives a random street whose own trees, houses or parasols keep none at the factory
amount: the built-in streets' ones from its own seed, and another seed's until one stands (`firstStanding`). The seven buildings among the houses have a switch for each group, `SceneCustomization.shopsVisible` and `publicsVisible`
(*Show Shops*, *Show Public buildings*): a place stands while either is on, whatever *Show Towers* says, and draws empty in a
turn of a group switched off (`SceneObjectRenderer.drawStaticObject`, `ThemePreviewScene`); data written before they
existed reads each as the single switch of older data and *Show Buildings* both on (`placeSwitchAsDrawnBefore`), in the store
(`WallpaperPrefs`, keys `shops_visible` and `publics_visible`, written down at the first edit by `pinPlaceSwitches`) and in a
theme, an archive or a backup (`sceneCustomizationFromJson`), and a theme written now carries `placesVisible` (either group
on) for a release that knows the one switch.

### Stateful vs. stateless drawing

- **Cached**: star field (`StarField.ensure`, laid out again only on a new screen or sky), hill silhouettes
  (`PaperRenderer.endlessHillPath`, four stretches' skylines kept by stretch number), static object
  runtimes, car runtimes. These build `SceneShape`s and object graphs, so rebuilding
  them per frame would be expensive.
- **Stateless, addressed**: clouds, precipitation, falling leaves, birds,
  mountain layers, lake decorations and lake sparkles. These hold no state at
  all beyond the clouds' fade (`CloudCoverFade`); each candidate's attributes are a pure function of its index.

### The candidate system

Every effect draws from a **fixed candidate pool** of constant size
(`CLOUD_POOL_SIZE = 41`, `PRECIPITATION_POOL_SIZE = 240`, `BIRD_POOL_SIZE = 6`,
`MOUNTAIN_POOL_SIZE = 4`, `LAKE_GLITTER_POOL_SIZE = 9`,
`LAKE_DECORATION_POOL_SIZE = 4`, `LAKE_SPARKLE_POOL_SIZE = 5`, `WAVE_POOL = 30` crests, `StarAmount.MOST = 400` stars; falling leaves are 3 to 13 per visible crown, `SceneObjectRenderer.leafSourceLeafCount`). Pool size is
part of the visual contract: it defines what 100% density looks like.

**Attributes are addressed, not consumed.** `CandidateNoise.value(seed, index,
channel)` is a pure MurmurHash3-finalizer lookup, so candidate 17's drift speed
is the same number whether it is the only survivor or one of the whole pool. Each
attribute has its own channel, so adding an attribute cannot disturb the ones
already in use.

**Density is a filter over that pool.** `CandidateThreshold.of(index, offset)`
is `frac(index × φ + offset)`; a candidate is present when its threshold is
below the density. Density is therefore linear (`d` keeps about `d × poolSize`),
monotone in both directions, and cannot move a candidate that stays. The
golden-ratio step keeps survivors evenly spread at every density and pool size —
an independent hash per candidate would clump badly in the four-candidate pools.

**Precipitation reads a local density, not a global one.** `CloudCoverage` is a
64-column field over the screen width, refilled by `drawClouds` from the cloud
copies it actually drew — after parallax, drift, wrapping and culling — and read
by `drawPrecipitation` as `intensity × coverage(x)`. `CandidateThreshold` is
unchanged; it is simply handed a density that varies with position. A drop
therefore keeps its x, phase and speed whatever the clouds do; only its
existence changes.

The kernel has a flat top: coverage is exactly 1 within a cloud's own silhouette
and falls smoothly to 0 across a margin `RAIN_SPREAD_FACTOR` times wider,
combining by maximum so an overcast sky saturates to exactly 1 and reproduces the
full drop set. Coverage 0 means no precipitation, with no diffuse floor anywhere. **With no cloud nothing falls**
(decision 98): the frame's `cloudlessSkyNow` (`LiveWeatherSceneRules.cloudlessSky`: no cloud placed and none still
fading, or after a forecast's lapse the theme's clouds off or at 0 %) stops the precipitation, the umbrellas, the waves
and the storm, and a forecast reporting rain or snow under less than a fifth of the sky in clouds is drawn with a fifth
(`forecastCover`). Under a cloud the field is 1 from the cloud's first frame whatever its opacity, so the rain under a
cloud fading in falls at once, and the rain stops in the frame the last cloud's fade ends.

This depends on `drawClouds` running before `drawPrecipitation` in the frame,
which it does unconditionally. Reversing that order would leave precipitation
reading a one-frame-stale field.

**A drop's colour is derived per frame, not declared.** The theme supplies
a day/night pair; the sky it falls through changes with the hour, the twilight
branch and the weather, and in eleven of the twelve themes there is an hour at
which the two carry the same Rec. 601 luma. `drawPrecipitation` therefore reads
the sky's luma at the two ends of a stretch of sky at least as long as the one a drop crosses —
the cloud band's own middle down to `PaperRenderer.PRECIPITATION_SKY_BOTTOM_FRACTION` (0.60, past the hills' top) — and
`PrecipitationContrast.standOffFromSky` carries the theme's colour toward white or black until it clears
that whole band by `PRECIPITATION_MIN_LUMA_GAP`, and no further. A colour already
clear is returned unchanged.

It is **one colour for the whole fall**, and that is forced rather than chosen: the
sky's luma is monotone down the fall and the drop's is constant, so whenever the two
are close the sky crosses the drop inside it, and any per-height correction would
have to sit above the sky at one end and below it at the other with no continuous
path between. Two samples suffice because both `skyAbove` and the luma weighting are
linear, so the ends bound the interval.

This reads `skyTopColorNow` / `skyHorizonColorNow`, which `drawSky` writes on every
branch, the horror sky's included.
The water's mirror and the struck waterline read the same two fields.

**Effect offsets are evenly spaced**, `(ordinal + 0.5) / EffectId.COUNT`, giving
a guaranteed minimum separation of `1 / COUNT`; hashed offsets can land close enough
together to select identical
candidate sets at most densities.

**Small pools keep at least one element** when the category is visible and
density is above zero (`fallbackIndexFor`), so a four-candidate category turned
down low reads as sparse rather than switched off.

Seeds come from `seedFor(ordinal) = theme.id.hashCode() xor (ordinal × 0x9E3779B9) xor SceneSalt.skySalt(skyNumber)`,
where `skyNumber` is the scene's seed's (`SceneState`), never 0, so the sky is the scene's own. `String.hashCode` is
specified exactly by the Java language, so a theme with the same scene seed produces the same values on every device and
every run.

Nothing here is cached, so nothing needs invalidating: a theme, size or
customization change simply produces different values on the next frame.

### Stratified selection, for the pools too small for a coin

`CandidateNoise` answers "what value does this slot get" with an independent
hash, which is correct when a pool has forty members and wrong when it has four.
The candidate system already knew that -- it is why density uses a low-discrepancy
threshold instead of a hashed one -- but the *attributes* kept flipping coins, and
the people system is the one place where the pool is four groups, the sample is
under a dozen people, and **the seed never changes for as long as a theme is
selected**. A clump there is not an unlucky frame; it is what that theme looks
like for ever.

`engine/SeededBalance.kt` is the correction. Two functions, no state:

- `rankOf(seed, channel, slot, slotCount, addressStride, addressOffset)` -- where a
  slot falls in a seeded ordering of its whole pool, computed for one slot at a
  time so it costs `slotCount` hashes and allocates nothing. Handing values out
  by rank makes a split exact rather than merely expected: with four groups and
  two values, two get each, always.
- `drawCount(seed, channel, index, slotCount, rate)` -- how many of a pool are
  drawn at a rate, as `floor(slotCount × rate + u)` for one seeded `u`. The mean
  is exactly `slotCount × rate`, so a declared rate is preserved, but the "none of
  them" tail is gone.

Both keep the callers' own addressing, so they decide which value a
slot receives and nothing about which slot is which. `PedestrianPopulation` deals
the four person kinds, the three group sizes, the three skin tones, the two
directions and the two pavement rows; `WindowOccupants` deals a building's
occupant count, over the windows its number of people was set on (`Deal.peopleWindows`), and their first windows across all of its own; `SilhouetteDeal` deals each building category's silhouettes. The stability contract is untouched:
a slot's value is still a pure function of `(seed, slot)`, so lowering a density
still removes particular slots and leaves the rest exactly as they were.

### Where a user's own settings live

Three tiers of settings, all persistent, beside the saved themes and the updater's own files:

| what | store | scope |
|---|---|---|
| Global preferences | `paperscrape_prefs`, flat keys | one set, theme-independent |
| **A theme's own customization** | `paperscrape_prefs`, one JSON key per theme (`theme_customization_<id>`) | **one per theme, unlimited** |
| The live edit | `paperscrape_prefs`, the flat per-theme keys plus `pending_customization_theme_id` | exactly one theme at a time |
| Saved themes: built-in overrides and standalone custom themes | `paperscrape_custom_themes`, one JSON blob | unlimited |
| Updater state | `paperscrape_update_prefs` | excluded from backup |
| Last update check's reply | `paperscrape_update_reply` | excluded from backup |

The middle tier exists because the live
edit is a **single flat key set shared by every theme**, and `ensureFreshPendingTheme` wipes it
whenever a setter arrives for a different theme -- without that guard one theme's values would
leak into the next -- so below
"Save this theme as...", a customization would survive only until the user touched a second theme.

The guard therefore **archives before it wipes**: the outgoing theme's state is serialised into its own
key, and the incoming theme's is restored into the scratch space if it has one. `resolveActiveCustomization`
reads, in order: the live edit if it is this theme's, then this theme's archive, then a saved
entry's baked-in customization, then the theme's default.

The archive uses `SceneCustomization.toJson`, the same serialisation `CustomThemeStore` persists
saved themes with -- so a customised built-in and a saved theme are the same bytes in two places
rather than two formats to keep in step, and the backup format gets both for free.

**The shops' colours and what was stored before them.** A JSON payload with no `shops` block --
a theme's archive, a saved theme, a backup's themes, a theme file, written when the shops wore the
Buildings colours -- is read with the Buildings colours it carries, modes included, so
it keeps the look it had. The flat live edit is the one place that keeps only what the user touched:
where it holds a Buildings colour, the shops and the towers are read as the pair the old build drew
them in (that colour, the old slate for the rest); where it holds none, both start from the theme's
new colours, as a theme never edited does. The first edit since writes that reading into the keys
and marks the space (`scratch_knows_shops`), so *Reset Shops* and *Reset Buildings* afterwards mean
the theme's own colours -- on a theme that is not built in, the ones `withStartingBuildingColours`
chooses for it (a copy of a built-in theme, that theme's). The
distant houses are absent from every older payload and read off.

**The public buildings' colours and hours, and what was stored before them.** A JSON payload with no
`publics` block -- written when the school wore the shops' colours and kept the shops' hours -- is
read against the theme it belongs to (`sceneCustomizationFromJson(json, theme)`; a backup's and a theme
file's entries know theirs, an archive its id, `themeKnownAs`): shops' colours that differ from that
theme's starting ones were changed by hand and are carried to the public buildings, otherwise the theme's
new pair (`publicsCarriedOver`); the public hours are the shops' hours it stored. The flat live edit reads
the same way while it has no public key of its own, and the first edit since writes that reading into the
keys and marks the space (`scratch_knows_publics`, `carryPublicsOver` in `ensureFreshPendingTheme`), so
from then on the two groups are apart and *Reset Public buildings* means the theme's own pair and hours
off.

### Backup and theme-share formats

Two documents, `prefs/AppBackup.kt` and `prefs/ThemeShare.kt`, with **separate schema versions and
separate `kind` markers**. They are not variants of one format: a backup is one user's whole app
and carries their API keys; a theme file is one look meant for a stranger and carries nothing
personal. Merging their versions would mean neither could change alone, and importing one where
the other is expected is refused by name rather than by a parse failure. Both carry a theme's `randomSourceId`
(decision 150), an additive field: a theme saved, restored or imported with it shows that random theme's stretches, one without
it its own street's, freed. Neither carries the scene's seed or position (`files/scene_state.txt`, decision 148) nor its buildings
(`files/scene_streets.txt`, decision 169).

Both parse into a whole document or an error, never a partial one, so validation and application
are separate steps. `prefs/BackupRepository.kt` supplies what DataStore cannot: the two stores have
no shared transaction, so an import snapshots the current state, writes both, and writes the
snapshot back if the second write fails.

**Both stores are read as they are, or not at all.** A backup and a restore read the settings
(`WallpaperPrefs.readSettings`) and the saved themes (`CustomThemeStore.readOnce`) once; where either
cannot be read just now (an `IOException`), the flows would serve a fresh install's values, so
`export` gives nothing and writes nothing, and `import` is refused (`BackupImportError.Unreadable`)
before it writes: no backup holds a fresh install's settings, and no rollback writes them back. The
screen says so (*Advanced & about*, Backup). A first write that fails has changed nothing, and the screen says that too.

**Two lengths are bounded.** A text setting -- a place's name, an API key -- is at most
`AppBackup.MAX_TEXT_SETTING_CHARS` (4 096 characters) wherever it comes from: the setter, the store and a backup cut a
longer one with one function (`keptText` over `cutWhole`, never between the two halves of a surrogate pair); one a backup
lacks leaves the phone's. A theme's name is at most `ThemeShare.MAX_NAME_CHARS` (100), typed in the name field or read
from a theme file, cut there without a word (`cutToName`, never between the two halves of a surrogate pair); in the saved
themes and a backup a longer name -- `uniqueThemeName`'s " (2)" can make one -- reads whole (decision 162). The document
itself is refused past `BoundedImport.MAX_IMPORT_CHARS`, never cut.

**Every value is read within its control** (decision 162). A backup, a theme file, the saved themes and the store give a
value no control writes as the control would write it, except these, which read as written: a theme's long name in the
saved themes and a backup, a chosen theme that does not exist, the people's and the scarecrows' colours, the village's
own amount inside its colours, the theme's palette and the street's cars. A value within its control's limits, and on
its step where the control has one (the hours), reads bit for bit.

- *Customizations*: every reader (`sceneCustomizationFromJson`, `WallpaperPrefs.readFlatCustomization`) passes what it
  reads through `SceneCustomization.keptWithinItsControls` before `DecorationExclusion` and `RainToSnow`: every amount a
  slider sets, *Intensity*, *Opacity*, *Variation*, the piles and the birds' weights within `AMOUNT_MIN`..`AMOUNT_MAX`;
  *Sun/Cloud Height* within `SUN_CLOUD_HEIGHT_MIN`..`SUN_CLOUD_HEIGHT_MAX`; the six opening hours at the quarter hour
  (`openingHourAsTheSceneKeepsIt`: one outside `OPENING_HOUR_MIN`..`OPENING_HOUR_MAX` taken round the clock first, 24
  kept as 24); the birds with `BIRD_COLOUR_COUNT` colours, the first ones kept and any missing as the theme starts them;
  every colour the picker sets opaque (`opaqueAsThePickerWrites`); the people's and the scarecrows' colours, which no
  picker sets, and the village's own amount inside its colours (`DistantHousesConfig.colours`), which nothing reads, as
  written; *Fall Colors* off under *Winter Colors* (`fallColoursKept`). A number that is not finite reads
  as the theme starts it in the flat live edit, and in a JSON payload as absent, as one past a `Float`'s range does
  (`optFinite`). A customization with nothing outside its controls comes back as the same object.
- *Settings*, from the store (`WallpaperPrefs.settingsOf`) and from a backup (`parseAppBackup`), the limits in
  `WallpaperSettings`: *Scroll speed* within `SCROLL_SPEED_MIN`..`SCROLL_SPEED_MAX` (`keptScrollSpeed`) and *Parallax
  strength* within `PARALLAX_STRENGTH_MIN`..`PARALLAX_STRENGTH_MAX` (`keptParallaxStrength`); the *Location* pair with
  both on as the device's (`keptCustomLocation`); a device location kind no choice writes (`wifi`, `GPS` in capitals,
  ` gps` with a space) as `network`, as the store reads it (`keptDeviceLocationKind`, `DeviceLocationKind.fromStorageId`),
  which a backup then writes; a latitude outside `LATITUDE_MIN`..`LATITUDE_MAX` or a longitude outside
  `LONGITUDE_MIN`..`LONGITUDE_MAX`, each on its own, as a fresh install's in the store and the phone's in a
  backup (`keptLatitude`, `keptLongitude`); the fixed hour at the nearest whole hour (`keptFixedHour`: taken round the
  clock first only outside 0..24, one that rounds past `FIXED_HOUR_MAX` as `FIXED_HOUR_MIN`, so 6.9999995 reads 7 and
  23.6 reads 0); the weather provider as the page shows it (`keptWeatherProviderId`: an id no choice writes,
  `visual_crossing` among them, reads Open-Meteo's, which a backup then writes, so a tap on Open-Meteo, shown chosen,
  over such an id changes nothing `LiveWeatherInputs.changed` compares and reloads no weather); a place's label and the
  three keys at most `AppBackup.MAX_TEXT_SETTING_CHARS` (`keptText`, above); a holiday calendar the page refuses
  (`SeasonalCalendar.refusedBySettings`) as the factory one in the store and as the phone's in a backup, judged before a
  backup's document longer than `AppBackup.MAX_CALENDAR_CHARS` is written again. A number that is not finite reads as a
  fresh install's in the store and as the phone's in a backup. A chosen theme that does not exist (one a
  backup names and does not carry) reads as its id, and the engine and the settings take it as Sunset (`ThemeCatalog.knownId`), and a theme's long name whole (above).
- *Controls*: every slider whose value a read keeps states its range with the readers' constants, the opening-hours
  sliders store the quarter hour (`quantiseToQuarterHour`) and the *Fixed time* slider the whole hour
  (`fixedHourAsTheSliderWrites`), each awaiting what it stores (`storedAs`), the coordinate fields accept the latitudes
  and longitudes the readers keep, and the *Hex* field gives a colour as the readers keep a picker's
  (`opaqueAsThePickerWrites`); the *Sun/Cloud Height* slider moves a fraction of its stored range
  (`sunCloudHeightFraction`), and the *Fixed time* slider's `0f..23f` is held to `FIXED_HOUR_MIN`..`FIXED_HOUR_MAX`
  (`ControlLimitsSharedTest`, `FixedTimeWrittenAtTheHourTest`).

**And the staging is uncancellable.** Snapshotting and parsing may be abandoned freely --
they change nothing on disk -- but from the first `replaceAll` onward the only states worth being
in are "both old" and "both new", so the two writes and the rollback are one `NonCancellable`
region. `import` is called from the settings screen's
`rememberCoroutineScope`, which Compose cancels when the screen is left, and a cancellation
between the two writes would otherwise leave half a restore behind *and* skip the rollback, because the rollback
would then suspend on an already-cancelled job. The window is milliseconds wide and needs no crash to
reach.

**Applying a restore is not the same as showing one.** `SceneTheme`
compares by `id` alone, `CustomThemeEntry` is a data class containing one, so a restored
`CustomThemeData` whose themes keep their ids is `==` to the one it replaced and
`collectAsState`'s default equality policy would suppress the change. `SettingsScreen` holds that state
under `neverEqualPolicy()` and refreshes `CustomThemeRegistry` from the same collector, so the
synchronous registry and the composition cannot disagree about which is current. The equality by
`id` is deliberate (the id is what every lookup in the app means by "the same theme"), and
`CustomThemeDataEqualityTest` pins both halves: it fails the day `SceneTheme` gains a content-aware
`equals`, which is when `neverEqualPolicy()` would stop being needed.

A shared theme carries the **resolved** scene and layout rather than a built-in id, so a theme
exported today still renders when that built-in is redrawn; `sourceThemeId` is provenance for
display and is never resolved against.

**What a backup leaves out is what the app worked out, not what the user chose**: the updater's state, the phone's
saved position and when the phone took it (`resolved_gps_lat`/`_lon`, `device_fix_taken_at`), the settings page's last
ask for a refresh now (`refresh_asked_at`: an event for this phone's wallpaper, not a setting, so a restore leaves it as
it is and asks nothing), and the Live Weather status line. Restored onto another phone, a position would place it where
it has never been.

**The position's age** is `device_fix_taken_at`: the moment the position was saved less its age when the phone handed it
over (`fixTakenAt`; a negative age, the clock moved back, is taken as just taken), written with every device fix by the
engine (`setResolvedGpsLocation`) and by *Update location now* (`setDevicePositionFoundNow`), each fix saved as the
position and that moment and nothing else (`putDeviceFix`). `device_fix_at` is neither read nor written (decision 166):
a store written before that holds it keeps it, and nothing deletes it (`DeviceFixAtNotWrittenTest`); such a store
without `device_fix_taken_at` shows its position with no age until the next fix, and nothing is written at the upgrade.

**The shooting stars' switch** is `StarsConfig.shooting`: the flat key `shooting_stars_visible` in the live edit, the
field `shooting` of the `stars` block in a theme's JSON (archive, saved theme, backup, theme file). A store, a saved
theme or a theme file without it reads it on, as every theme ships it.

**The winter palette's snow is computed, not stored** (`engine/GroundSnow.kt`): no key, no JSON field and nothing in a
backup or a theme file changes with it; the hills' and mountains' colours stored are the user's.

### Theme previews

`engine/ThemePreviewScene.kt` describes what one theme's gallery card contains: sky colours, the
hill colour, the mountain peaks, the lake band, and a list of objects, each an (x, ground y, scale)
plus the sprite parts the renderer itself blits for that object, at the renderer's own offsets.
`ThemePreviewScenes.forTheme(theme, customization)` builds it, and every object in it is
conditional on the same flag the wallpaper reads — `lake.drawsWater`, `snowmen.visible` with its
density, `winterColorsEnabled`, `halloweenEnabled`, `mountainsFront.visible`, and so on — so a preview
cannot contain something the scene would not. That includes the amounts: at 0 % the card
draws none of what the wallpaper draws none of (the lake, the trees, the houses, the decorations, the
clouds, the birds, the stars, the rain, the boats), where the switches read off. The gallery passes the customization the wallpaper
would draw the theme with -- `CustomThemeRegistry.resolveActiveCustomization`, the engine's own
resolution: an edit in progress, then the theme's own edits, then a saved copy, then the defaults.

**Colours and landscape come from the scene's own rules too.** The card is one real moment
of the wallpaper's day -- `ThemePreviewScenes.cardPhase`: noon, midnight for the two night themes,
19:00 for Sunset, whole hours the fixed-time slider can set -- and at that moment its sky is
`SkyGradient` (the function `PaperRenderer.drawSky` paints with), its hills, mountains, water and
building walls are blended on that moment's `dayBlend`, its road is `SceneObjectRenderer.roadColor`
and appears only where `SceneObjectRenderer.drawsRoad` says the scene has one (a car at some hour, or *Keep the road*), its palms are where
the Palms switch puts them, read as the wallpaper reads it (`palmsShown` of the layout's own
`hasPalmSlots`) -- and with palms in the trees' places under the Christmas layer, a fir and a
palm as the scene keeps them, asked of the layout's own kept slots through `keepCandidate` and
`palmSpeciesApplied` (`cardTrees`: the firs stay firs among the palms) -- and its
mountains are `PaperMountain`'s parabolic arch.
The objects in front take the same moment too: a tree, a car or a decoration wears
`ObjectVariantConfig.colorAt`, which is what `colorFor` paints an instance of that variant with, a
palm carries `nightShadeAt` as a `PreviewSprite.shade` that the painter hands to `SpriteBlitter.draw`
as the wallpaper does, the clouds blend their pair on the same `dayBlend`, a pumpkin is carved
where `halloweenEnabled` is on, and a penguin's belly is `SceneObjectRenderer.PENGUIN_BELLY_COLOR`.
An autumn crown darkens at night as the wallpaper's (`SceneObjectRenderer.fallCrownColour`); under the winter palette the
hills and mountains and every lying snow -- the roofs', the caps', the cars' -- take the wallpaper's snow colour at the
card's moment (`GroundSnow`). With *Fireworks* on and a night card it shows three of the wallpaper's paper flowers, open,
built by the same `FireworkEffect.petalCorners` (`CARD_FIREWORKS`); a shooting star, a moment in a still picture, it
does not show.
At night a house lights the windows the wallpaper's would at the first moment of its roster (the
same `WindowRoster` from the same seeds, the lit panes as `PreviewSprite`s with a `rectWidth`, flat
cards the painter draws over the dark glass). The card draws no porch light, car lamp, beacon, wheel,
window occupant or chimney smoke, at any hour. Of the seven buildings among the houses it draws three of
the street's first stretch of decks -- the buildings of three of the first copy's places,
one for each row of the size table and the nearer of two in a row (`StorefrontStreet.firstStretch`,
`cardPlaceOf`; two of a built-in street's five places are left out) -- each in its group's
colours and hours, shut with blinds and a shutter -- the shutter the wallpaper's own bands
(`DoorShutter.forEachBand`, one sequence for both) cut from the door's outline, flat cards of that shape
(`PreviewSprite.outline`); and its towers only where the
wallpaper keeps one (*Show Towers* on and *Towers* above 0 %); each building among the houses while its group's switch is on. With *Lights on the buildings* on its buildings carry the
wallpaper's Christmas decorations, the points from `ChristmasDecorations`, the one sequence the wallpaper draws from too
(`drawDecorations`, its sill strings; the villages' bulbs are `DistantVillage`'s, as on the wallpaper), laid out as parts marked `PreviewSprite.decoration` -- the
bulbs as discs (`discRadius`, which the painter draws with `SpriteBlitter.drawDisc`, the circle of a Canvas), a tower's star as an
outline, the wreaths as `deco_wreath` blits at their own `PreviewSprite.scale` -- still and lit, a little larger than the
wallpaper's (`cardDecorationFactor`: the smallest of a building 2 px or a little more on the BV6600's gallery card), the strings
without their cords. With *Halloween decorations* on its houses and shops carry theirs, the points from
`HalloweenDecorations`, the sequence `drawHalloweenDecorations` draws from too, as parts marked `PreviewSprite.decoration` as well:
still, one cobweb a building at the corner the wallpaper hangs it, tinted from the card's walls (`PreviewSprite.tint`, mirrored
or not), the jack-o'-lanterns' candles lit as much as the card's night is, as the wallpaper's (none on a day card),
`cardHalloweenFactor` times their size (their narrowest band 2 px on the BV6600's gallery card).

It holds **no Android type beyond resource ids**, which is what makes "what does this theme's
preview contain" a unit-testable question; `ThemePreviewSceneTest` pins the characteristic object
of each of the twelve themes and, in both directions, that nothing a theme has switched off is
drawn. `ThemePreviewTruthTest` compares each card with the scene the same customization
builds: every family the scene draws is on the card, every boat and dolphin has its ink in the
water, nothing is more than half covered by what is drawn after it, (R4) the sky, hills,
mountains, water and road are the wallpaper's own at the card's moment, and (R5, R6) every
car body ends on the floor the card gives it, measured off its PNG, a fir stands on a card only
where `SceneObjectRenderer.drawsFirs` lets the wallpaper stand one, and (R7, R8) every tinted
object, palm and cloud wears the wallpaper's colour or shade at the card's moment and a pumpkin is
carved where the wallpaper carves it -- on the built-ins, on customizations no built-in ships, and on
a theme saved under a `custom:` id.

Both places that show a preview -- the gallery card and the strip at the top of World & scene --
go through `ThemePreviewGeometry` (one 4:3 shape, one uniform scale, no per-call-site crop or
fitting factor) and through the same scene builder, so they cannot drift apart. World &
scene passes `forceNight` to see night colours; the gallery never does.

`ui/ThemePreview.kt` replays that description into a Compose `Canvas` through `CanvasSceneTarget`
and the same `SpriteBlitter` the wallpaper uses. There is no GL context, no animation, no timer and
no per-card bitmap: the description is built by `ThemePreviewScenes.forScene` for the scene's seed and the stretch under
the wallpaper's middle (`SceneState.shownStretch`, decision 149), off the main thread (`produceState` on
`Dispatchers.Default`), the card blank until the first is ready and kept until a new one is; sprite pixels come from
the process-wide `SpriteCache`, and a card costs one static blit per sprite part it lists (the
dealt buildings are most of them) on composition and on scroll, and nothing at rest. Rain, snow and falling leaves
are painted over the whole card, as the wallpaper paints them; stars stay in the sky.

### The automatic-theme calendar

Two tiers, checked in order: four **occasions** (Easter, Halloween, Christmas, New Year) over four
**seasons** (winter, spring, summer, autumn). An occasion passes *over* whatever season is beneath
it; seasons partition the year and cannot overlap each other. The first match wins, and the order
is `CalendarWindow`'s declaration order — code, not configuration.

**The seasons are a continuous ribbon**, so with the factory seasons an occasion the user shortens
always has a season underneath it.
The four seasons start on the first of their month (1 Dec, 1 Mar, 1 Jun, 1 Sep),
which is the meteorological convention; winter's last day is stated as **29 February** so a leap day
cannot fall out of the ribbon, and in a common year no date can equal it.

Autumn is one entry, and Halloween taking October back from it is the
tiers doing their job.

**The dates are the user's, and only the dates.** `SeasonalCalendar` holds a span per window and
two offsets for Easter; it is persisted as versioned JSON under one preference key, and it records
**only the windows that differ from the factory**. An install that has never opened the calendar
screen therefore has no key, resolves exactly as a build without the feature would — which is what
`SeasonalCalendarIdentityTest` checks against a transcription of the v5.0 table — and follows a
future release that moves a factory boundary. Resetting removes the key rather than writing a
document that agrees with today's defaults.

Easter is the one window with no dates. Its Sunday is Computus, and what the user sets is the
window's length either side. It is also exempt from the overlap check: it is first in precedence and
wins wherever it lands, and it moves by up to five weeks between years, so a year-free "does Easter
overlap Halloween" has no answer and a validator that produced one would be inventing it.

`themeForDate` still returns `String?`. With the factory calendar nothing can be uncovered, but a
user may move a season and open a gap; the caller falls back to the hand-picked theme, and the
settings screen names the uncovered dates rather than leaving them to be discovered on the day.

### The seasonal launcher icon

The app icon follows the date through **this same calendar** — the user's own windows, not a civil
calendar of its own. Moving the start of winter on the Holiday calendar screen moves the icon with
it, which is the point: two ideas of "winter" in one app is a duplicate that gets paid for the day
they disagree.

It follows the **date**, not the theme on screen. `autoThemeByDate` is opt-in and off by default,
so an icon that followed the scene would never change for most users; the icon is a calendar
indicator, and in December a user who picked the beach by hand sees a Christmas icon over a summer
scene by design.

**Eight windows, six icons.** Five are seasonal (the four seasons plus Christmas, the one occasion
with a drawing of its own) and one belongs to no season. Halloween, Easter and New Year have no
icon and take the icon of the season they fall in — *derived* by asking the calendar which season
covers that date, never tabulated, so a user who drags a season drags this with it.
`SeasonalIcon.DEFAULT` is the shipped sunset town: it is what the manifest enables, so a fresh
install never shows a season that is not the season, and it is where a calendar with a gap in it
lands.

**The mechanism is `activity-alias`.** An app cannot change the icon it declares; it can only
choose which of its launcher entries the system draws. `ui.SettingsActivity` carries no
LAUNCHER filter — six aliases do, exactly one enabled at a time — and `LauncherIconSwitch` enables
the new one **before** disabling the old, so the package is never momentarily without a launcher
entry for a launcher to react to.

**`DONT_KILL_APP` is the whole of the safety argument.** This process is the live wallpaper.
Without the flag the platform kills it, and the home screen is black until the system
re-binds the service; with it, the engine object is the
same one before and after. The flag cannot be passed from outside the app, which is why this is
code and not a script.

**Nothing polls.** The wallpaper's service registers one receiver for `ACTION_DATE_CHANGED` (plus
`TIME_CHANGED` and `TIMEZONE_CHANGED`), in code rather than in the manifest
(`PaperWallpaperService.dateReceiver`) — implicit broadcasts have been refused to manifest receivers
since Android 8, and the process is already alive whenever the wallpaper is set, so there is nothing
to wake. A registered receiver costs nothing until it fires: no alarm, no job, no wakelock. On each
broadcast `SeasonalIconController` puts the new day's icon on, and each engine chooses its theme by
date again, redraws if it changed, and wakes its loop to work out the new day's sunrise and sunset:
the icon and the theme change together. One receiver serves both because the controller and the
receiver live alike, from the service's `onCreate` to its `onDestroy`. A device whose wallpaper is
not this app runs none of it and corrects itself the next time the wallpaper or the settings screen
starts; the settings screen reads its icon's settings with `readSettings`, and leaves the icon as it
is when they cannot be read just now.

A second receiver, for `ACTION_SCREEN_OFF` (`PaperWallpaperService.screenOffReceiver`, registered in code: a manifest
receiver cannot have this broadcast), does one thing: each engine not shown since its loop's last park puts the hidden
hour's weather job back (`PaperEngine.onScreenOff`, decision 163).

### Theme resolution

```
settings.themeId
   └─ if autoThemeByDate → SeasonalThemeRules.themeForDate(settings.seasonalCalendar) may override
        └─ CustomThemeRegistry.resolveActiveCustomization(themeId, pending…, themeCustomizations)
             ├─ in-progress live edit (if tagged for this exact theme), or
             ├─ this theme's own archived edits, or
             ├─ a saved entry's customization (built-in override or custom theme), or
             └─ defaultCustomizationFor(themeId)
                  └─ .withResolvedDayNightColors()   ← automatic pairs, once
```

### Windows, and what colour one is

Every window in the scene crossfades from the day's glass on the frame's own `nightGlow`:
`SceneObjectRenderer.WINDOW_GLASS_DAY` (`#B9CBD9`, cool glass) to `WINDOW_GLASS_NIGHT` (`#FFE79A`,
warm light) when it is lit, and to `UNLIT_GLASS_NIGHT` (`#343B47`, dark glass) when it is not.
`windowGlassColor` and `unlitWindowGlassColor` are the only places that blend those constants (a
house's window across a change is blended between the two results, `drawLitPanes`, and a business's -- a
shop's, the school's or a tower's -- across its closing, `businessGlassColor`), and two places
read them: the buildings (`drawNeighbourhoodBuilding`) and the gallery card for the buildings
(`ThemePreviewScenes.neighbourhood`), which reads the same functions rather than a second crossfade; the village on the
mountains lights its own windows (`DistantVillage`).

**A piece's glass is one `GLASS_MASK` part**, and the composer computes its colour once per
building. Every building but a house lights all its glass together, and its night is scaled by the
opening hours of its group -- the towers', the shops' or the public buildings' (the school's: the fire and
the police station never close, `Storefront.keepsHours`), by what the building is
(`SceneCustomization.opennessFor`, the rule its colours follow; all three off by default and then
arithmetically absent): outside their hours their glass is unlit -- the day's glass by day, the dark
glass at night, reached over the doorway's two seconds (`businessGlassColor`, `WindowWalk.Doorway.glassAt`) -- and their window
occupants walk out one at a time in the minute before a closing, the glass going dark at the closing minute
once the last is out, and walk in at the opening minute, the glass lit over two seconds first
(`BusinessHours.peopleAt`, `WindowWalk.Doorway`); shut, the building shows its blinds and its door's shutter
(`drawShut`). **A house lights half its windows at
night**: its glass mask is drawn in the dark glass and each lit pane is a flat card laid over
it, the pane less `LIT_PANE_INSET` (`drawLitPanes`), at the panes the generator lists for each house
piece (`BuildingPiece.panes`). Which panes are lit, and who stands at the windows of a building, is the building's
`WindowRoster` -- and at the hours how many of them are in, its doorway: worked out once when the scene's objects are
built -- for each alternative a house or a tower is drawn as (`giveAlternatives`), for each of the seven buildings in the
places (`storefronts`) and for the near row's seven (`nearShops`); the runtime that holds alternatives has none -- and
read every frame from the scene's clock, so it changes one thing at a time, every
half minute to a minute, and allocates nothing. By day both colours are the day's glass. The lamp by a door lights with the building's
`glassNight`: unlit paper
by day, lit at night, dark while its building is closed. The houses' windows never consult the
opening hours — one line, `glassNight`, which `BusinessHoursWiringTest` pins along with the occupant
path's own exemption (a house keeps no doorway), the way `SkyscraperWindowTest` pins the colour coupling.

**Nobody at a window appears or vanishes: they walk** (`WindowWalk`). When the roster moves a
person, they walk sideways out of their window, hidden by the wall beside it, and into the other from
its side -- along one floor in one stretch, to another floor out of one window, a few seconds on the
stairs and into the other; the same person, whose look is dealt from the window they first stood at
(`WindowRoster.Plan.origin`). A house's windows are rooms, so its walker is seen only through the two
windows of the move, and one walking into the room only through the window left, toward the house's middle; a business's floor is one room, most of its windows side by side behind posts
narrower than a person, so its walker is seen through every window of the floor they pass. At the hours, each business's `WindowWalk.Doorway`
walks its people out, the last in the order of before first, and in, one at a time -- the one part of
the windows that remembers, because the hours move a minute at a time and a walk takes seconds; it is
kept on the building's runtime -- for a tower on the alternative it is drawn as -- and handed on when
the list is rebuilt, each alternative's to the same silhouette's (`rebuildStaticRuntimes`, decision 154;
`RebuiltListDoorwaysTest`, `DrawnRostersOnlyTest`). A cut -- the hour jumping more
than five minutes between two frames (the screen off for an hour, a fixed hour moved, the clock set),
or the opening hours changed (`SceneCustomization.sameOpeningHours`) -- settles the doorways at once,
as the sky and the glass change at once; any other change of the settings leaves a walker walking.
Everybody of a building is worked out once for its frame into `WindowWalk.Figures` (reused arrays):
whoever stands still is drawn whole, whoever walks is drawn cut to each pane they are seen
through (`drawSpriteClipped`), in front of anybody standing there; a light a walker takes along lights
before they reach the window and goes out once they have left it (`WindowWalk.litAmount`).
`WindowWalkTest` holds it on the JVM over every building of the twelve streets frame by frame,
`WindowWalkRenderTest` on the real renderer on the device, `FrameAllocationTest` and `GlDrawCallTest`
while somebody walks.

**A tintable window asset is a white mask.** It is a *weight* mask summed over the
piece's fixed layer rather than a whole sprite multiplied by a colour — the people's system —
which is also why the frame around a pane cannot be washed out by the glass's own
tint: the two are different layers.

`SkyscraperWindowTest` reads the source and pins the coupling: the one glass call site asks
`windowGlassColor`, the gallery asks the same function, and a house's glass and the two stations' ignore
opening hours while every other building's follows its group's, so the JVM suite catches what otherwise only
a golden would.

### Automatic day/night colours

Every colour the user can edit that exists as a **day/night pair** carries an
`AutoColorMode`: `MANUAL` (the default),
`FROM_DAY` (the user sets day, the night half is derived) or
`FROM_NIGHT`. Single colours — the sun, the moon, the four bird colours, the
sunrise/sunset sky bands — have no mode, because there is no twin to derive
from or for.

`DayNightColor` is the only implementation of the transform, and it is plain
Kotlin with no `android.*` import so that `ThemePreviewScene` (which
deliberately avoids the platform) and the JVM tests run the same code the
wallpaper does.

It works in **CIELAB**: hue held, `L*` ×0.28, chroma ×0.72, and
a small push towards blue (`b*` −6, scaled by the daytime lightness so black
stays black). Out-of-gamut results are gamut-mapped rather than clipped —
clipping a darkened red pinned green to zero and dragged the hue towards
magenta.

The two factors come from the band the twelve built-in themes author their own night
colours in (`L*` 10.9 to 29.6) and are checked across a matrix of eleven
surface kinds by `DayNightMatrixTest`, not against a single colour.

Two properties are worth stating because the design turns on them:

- **It is applied once**, at the single choke point above, so the renderer, the
  settings screen and the theme gallery cannot disagree and nothing derives a
  colour per frame. A customization with every pair on `MANUAL` is returned as
  the same instance, so the feature costs nothing to anyone who ignores it.
- **A derived colour is never written back.** The DataStore and every saved
  theme keep the user's own two values whatever the mode is; the derivation
  produces a copy for drawing. That is the whole of the reversibility promise:
  switching a pair back to Manual restores exactly what was picked by hand,
  because nothing overwrote it. The settings screen shows the derived half
  greyed and inert.

The persisted form is one string key per pair (`…_auto_mode_1`,
`hills_auto_mode`, `sky_auto_mode_high`, …) plus the matching JSON field. Both
readers default to `MANUAL` when the key is absent, so themes and backups
written without one restore as they were, with no schema version bump.

### Structural vs. cosmetic configuration changes

`PaperRenderer.syncObjectRendererWithTheme()` runs every frame and resolves in
three tiers:

1. **Identity fast path.** The engine assigns `sceneCustomization` a fresh
   instance only when a preference actually changed, so a reference comparison
   settles the common case without walking the config.
2. **Full reconstruction**, only when the *layout* changes — a different theme
   id, or a custom-theme edit/reset/delete signalled by the registry
   generation. Those are the only inputs to `SceneObjectCatalog.layoutFor`.
3. **In-place update** for everything else:
   `SceneObjectRenderer.customization` is assigned and decides for itself what
   to rebuild.

Only `ObjectVariantConfig.visible` and `.density` can change *which* objects
exist, because those are the only fields `keepCandidate` and the car selection
(`CarSelection`) read. One more field changes *what* a kept object
is: the Palms switch -- `palmsEnabled` on a layout that plants palms, and
`palmsInsteadOfTrees` on one that plants none -- which
`palmSpeciesApplied` resolves when the static list is built, so both are
compared too. And while
`palmsInsteadOfTrees` is on, the Christmas firs (`christmasFirsEnabled`): a slot that stands as a fir
(`SceneObjectRenderer.standsAsFir`, the drawing's own rule on the same seed)
stays a tree among the palms, so the layer decides which slots are palms and is
compared then, and only then. Everything
else — every category colour, the sky/stars/clouds/precipitation/rainbow/
mountain/lake/bird sections, hill variation, the seasonal palette flags — is
consumed at draw time.
`SceneCustomization.staticStructurallyEquals` encodes that distinction and decides the static list's
rebuild, as a pure, allocation-free field comparison (not a hash: a collision would silently skip a needed
rebuild). `.carsStructurallyEquals` decides no rebuild: it states, and `SceneCustomizationStructureTest`
pins, which fields of the cars can change the set of cars drawn at any hour.

The static and car lists are compared separately so that changing, say, house
density rebuilds the static objects **without** resetting every car's in-flight
`progress` along the road. Rebuilding the static list is visually free, since
what a `StaticRuntime` holds is derived deterministically from its spec -- its
`idleSeed`, its drawn depth, a building's roster and windows -- except a building's
doorway at the hours, which the rebuild hands to the new list; rebuilding the car list is not, which is why it is gated on the cars'
**visibility** alone. A car *density* change rebuilds nothing at all:
the slider maps to an explicit count (no car at 0%, all ten slots at
100% — `CarSelection`), every inventory slot keeps a ticking runtime whatever
the count, and membership flips per car only while that car is off the drawn
span of its loop — so an addition drives in from the edge, a removal finishes
the pass it is on, and nothing pops into or out of the middle of the road.

---

## 5. Asset management

### Current state

All scene sprites are PNGs in `res/drawable-nodpi/`. `nodpi` is deliberate:
sprites are scaled by an explicit `canvas.scale()`, so Android's automatic
density scaling must not also apply.

`SpriteCache` decodes a resource (`inScaled = false`) when it is asked for and not held, into a
Kotlin `object` shared by every engine in the process — a wallpaper process can host
the picker's preview engine and the live engine at the same time.

Bookkeeping (keys, byte sizes, LRU order) lives in `SpriteCacheIndex`, a pure
`IntArray`-backed structure. That is not incidental: a
`ConcurrentHashMap<Int, Bitmap>` would box the `Int` key on **every** lookup, and
resource ids are far outside `Integer`'s small-value cache, so every sprite blit
would allocate an `Integer`, inside `Integer.valueOf` where the source does not
show it as a `new`.

`onTrimMemory(level, anyEngineVisible)` applies `MemoryPressurePolicy`, evicting
least-recently-drawn sprites to a fraction of current usage, or everything when
the process is a kill candidate. Sprites are dropped, never `recycle()`d:
dropping the reference is enough for the platform to reclaim the pixels (bitmap
storage has been GC-tracked native memory since API 26) and `recycle()` would
risk an `IllegalStateException` if a reference were still held.

**`SpriteCache` is synchronised**: every entry point is `@Synchronized`, because
rendering runs on each engine's own GL render thread and a process can host two
engines, so a draw can meet a trim or another draw in the cache (§3, *Scene state is
owned by the render thread*).

Measured footprint if every sprite is decoded. **The figures are deliberately not written
down here.** `inventory` measures them from the shipped PNGs, and a number
copied out of it into this document would be stale the next time a sprite changes.

```bash
cd tools/assets && python -m paperscrape_assets inventory   # writes reports/runtime-inventory.{json,md}
```

**`tools/assets/reports/runtime-inventory.md` is evidence of the run that produced it, not a
live view**, so regenerate it before quoting it. `validate` refuses to pass on a stale one.

What is structural, and therefore worth stating here rather than counting:

- **Every canvas is a whole multiple of the 3 px authoring grid.** `SpriteGeometryTest` fails
  the build if one is not.
- **No two shipped sprites are pixel-identical** (the same pixels, however compressed). `validate` fails on an undeclared duplicate
  pair: one drawing under two names is two decodes, two atlas entries, and two files that can
  be edited apart in one place only.
- **Total decoded size is capped**, and the cap is what the memory-pressure policy and the
  atlas are sized against. `SpriteGeometryTest` asserts both it and the rule that no single
  sprite may take more than an eighth of it; the cap's current value lives in that test, which
  is the only place it can be raised deliberately.
- **A person is fixed art plus one weight mask per colourable region**, so one drawing serves every
  colour. A shape ships as `<shape>_fx` (everything that does not follow one of the
  four colours, plus the dark half of everything that does) and up to four masks `_ms _mh _mt _mb`
  (skin, head, shirt, trousers), and the engine recomposes `fixed + Σ (mask × colour)` at the blit.
  Both are written by `tools/generate_people_layers.py`, which also writes the engine's lookup
  table; `PeopleLayerAssetTest` checks the sum against the drawing. **Every mask is a full canvas in
  its PNG and a fraction of one in texels** — see the crop in §3.

Transparent margin is not accounted as waste, because it is not
incidental. Each sprite declares a `contentBox` and an anchor rule, and the
margin around the content is what the anchor is measured against: `palmtree_fronds`
hangs its fan above a declared attachment point, `sun_body` and the moon's phases are
centred in canvases their artwork deliberately does not fill. Cropping any of them
would move the sprite rather than save anything.

### The source pipeline

Whatever renders a shipped sprite is committed beside it: an SVG source, rendered by `tools/assets/`,
or a generator script that the sprite's registry entry names (the people's layers and the
neighbourhood's pieces).

`tools/assets/` is **offline developer tooling: Gradle
never invokes it and the app does not depend on it.** The pipeline is

```
SVG source  ->  version-pinned deterministic rasterisation  ->  PNG
```

| Piece | Role |
|---|---|
| `sources/sprites.json` | Registry (schema 4): one entry per shipped sprite, declaring size, content bounding box, anchor rule and anchor, scale convention, tint class, usage, and either an SVG source or a stated reason there is none |
| `sources/svg/` | The SVG sources |
| `paperscrape_assets/raster.py` | The one rasterisation path, plus a probe that hashes a fixed document to detect toolchain drift |
| `paperscrape_assets/fit.py` | Geometry recovery by sweeping a parameter against a shipped PNG |
| `paperscrape_assets/callsites.py` | Syntactic resolution of sprite blit call sites in the Kotlin sources, so declarations can be compared against the code |
| `paperscrape_assets/normalize.py` | The padding and grid normalisation rule: co-registered groups, exclusions, and the crop plus origin compensation each sprite needs |
| `paperscrape_assets/fidelity.py` | Comparison metrics and the three verdicts |
| `paperscrape_assets/cli.py` | The command line, run from `tools/assets` as `python -m paperscrape_assets <command>`: `probe`, `inventory`, `validate`, `normalize`, `fit`, `render`, `compare` and `all` |
| `paperscrape_assets/registry.py` | The registry's format, and its validation against the shipped set |
| `paperscrape_assets/inventory.py` | Read-only measurement of the shipped PNGs: decoded bytes, padding, duplicates |
| `paperscrape_assets/report.py` | The JSON, markdown and comparison sheet written under `reports/`, and the check that a committed report is not stale |
| `staging/` | Rendered output. Never `res/drawable-nodpi/`; the CLI refuses an output path inside it |
| `reports/` | Committed measurements, including a visual comparison sheet |

### Padding and grid normalisation

A sprite's **normalised content box** is the union of the measured alpha bounding
boxes of its co-registered group, rounded outward to a multiple of
`SPRITE_PIXELS_PER_UNIT` for a `SCENE_UNITS` sprite and of 1 px for a
`CANVAS_PIXELS` one. The sprite is cropped to that box and its call site's origin
is compensated by `trim / unit`. `SpriteBlitter` places the bitmap's own pixel
(0,0) at the origin, so the crop and the compensation are one change: either
without the other moves the sprite.

Three properties of the rule are the reason it is a rule and not a per-sprite
judgement:

- **Outward rounding keeps the compensation an integer.** The blitter multiplies
  the origin by the same unit the compensation divided by, so cropping to the
  measured box would produce fractional units that return as sub-pixel positions
  and get resampled through `FILTER_BITMAP_FLAG`. The price is up to `unit - 1` px
  of retained padding, which is load-bearing rather than leftover.
- **The union holds a lookup group together.** The sprites selected from a
  table at draw time are blitted through a single origin literal — the walk
  frames, the window occupants, the car drivers. Their content boxes differ, so a
  per-member crop would need per-member origins that do not exist, and the walk
  cycle would jitter. Sprites that merely share an origin *value* are not a group:
  two call sites with their own literals each take their own crop.
- **A trimmed side keeps at least one transparent pixel, because the margin is what
  the filter reads**. This is the general rule and it is worth stating on its
  own; see below.

#### The transparent margin is part of the drawing

**"Crop to the ink" is not neutral for a scaled, filtered blit, and this is the
general statement of it.** A sprite's outermost transparent pixel is not waste: at
the destination pixel that straddles the drawing's edge, the bilinear sampler reads
the ink texel *and the transparent one beside it* and blends them. Take that pixel
away and the sampler has nothing on that side, so it **clamps to the edge** and reads
the ink twice. Nothing has moved — the ink is at the same coordinates in the sprite's
own space and the origin compensation keeps it there on screen — but the rasterised
edge is heavier than it was.

Measured on the BV6600, cropping `dolphin_body`, `sailboat_hull` and
`sailboat_sail` tight to the grid: **6 pixels changed in each of three lake goldens**,
up to 70 levels on a single contour pixel, in frames where the other 288 000 were
identical.

So the rule, wherever a sprite's border is removed: **the crop leaves a guard pixel on
every side it trims.** A side whose ink already reaches the canvas edge is left alone —
no margin exists there to preserve, the sampler has been clamping since the sprite was
authored, and the crop is not what did it.

**Where each draw path stands against it:**

| path | who removes the margin | covered? |
|---|---|---|
| `tools/assets` `normalize --apply` | crops the shipped PNG | **yes** — `normalised_box` steps one grid cell out on any trimmed side |
| `GlTextureCache.cropToContent` → the atlas | crops the *reduced* bitmap to zero margin before upload | **yes** — `GlTextureAtlas.add` uploads every entry inside a one-texel transparent border, which its own "Bleeding" note exists for: *"a bilinear sample that strays past an edge finds transparency rather than the neighbouring sprite"*. The guard pixel `cropToContent` removes is put back before any sampler sees it |
| `GlTextureCache.uploadStandalone` | same crop, no atlas | **no** — `GL_CLAMP_TO_EDGE` with `GL_LINEAR` is exactly the clamp described above. Reached only where the device keeps the square page (§9, item 11): with the tall one `GlAtlasOccupancyTest` finds **zero** standalone entries, after a long use too. Where a sprite spills into it, its edge is the heavier one |
| `CanvasSceneTarget` | blits the PNG as it ships | **the PNG is the only guard it has**, which is why the asset-side rule is where this had to be fixed |

The atlas's border and the asset tool's guard pixel are the same invariant one layer
apart. Two of the four rows above solve it independently and one is not covered, only
seldom reached, so a change to any of them has to keep the others in view.

### Checks on the sprite set

`normalize` runs in check form as part of `python -m paperscrape_assets all`. **The invariant
it enforces does not describe the whole shipped set**: the asset library places drawings
inside canvases sized on the grid and declares the content box, so a number of sprites carry
margin on purpose and cropping them would move them — `normalize` in check
form reports which, and `EXCLUSIONS` in `normalize.py` names the deliberate ones with their
reason. On the JVM side,
`SpriteGeometryTest` asserts what is true of the set as a whole —
every canvas on the 3 px grid, a ceiling on total decoded bytes, and no single
sprite taking more than an eighth of it. The byte ceiling is the part that
matters: it is what a memory-pressure policy and an atlas are sized against, and
stating it directly is more honest than inferring it from per-sprite margins.

Two other sprite tests sit beside it, both reading the PNGs rather than the code:
`SpriteVariantTest` (no two sprites are the same bytes, and the seasonal pairs
differ) and `SpriteTintClassTest` (every tinted sprite is a
light neutral mask, every untinted one carries colour).

**Determinism** rests on an exactly pinned `resvg_py`, chosen over a cairo-based
rasteriser because it carries its own scan converter instead of binding to a
system graphics library. Output that varied with the host's libcairo would make
"reproducible" mean "similar on this machine". The pin is verified rather than
declared: `probe` renders a fixed document and compares its hash to a recorded
value, so a toolchain change is detected instead of silently invalidating every
recorded figure.

**Coverage: every sprite carries a registry entry, and every sprite either carries an
SVG source or names the generator that writes it.** The second group is the
people's layer files and the neighbourhood's pieces, which declare `source.kind = "none"` and name
`tools/generate_people_layers.py` or `tools/assets/buildings/build_neighbourhood.py` in their reason.
`validate` prints the three numbers — entries, sources, declared gaps — which
is where to read them.
`tools/assets/README.md` states the registry-to-`res` relation as a rule rather than a
count, and `tests/test_registry_coverage.py` enforces it.

### The manifest, and what checks it

Schema 4 declares, for every sprite, the metadata the asset rules require: a
`contentBox`, an `anchorRule` with the `anchor` it derives, the scale
convention, the tint class and the season. `contentBox` is re-derived by `validate`
rather than trusted, so it cannot drift away from the PNG it describes.

`star_sparkle`'s `notes` record a disagreement between the manifest the asset library came with and the shipped call
site: the sprite was declared `CANVAS_PIXELS` there, and the registry keeps the call site's `SCENE_UNITS` (the gallery
card's tree lights draw it at the card's scale).
Size, convention and origin are only correct together; when two of them
disagree the answer comes from whichever was actually re-derived.

The manifest is **tooling-side only.** No Kotlin reads it, nothing in the Gradle
build depends on it, and the APK is unaffected by its existence. Consuming it at
runtime would need a per-sprite lookup on a draw path.

What it does do is close a gap. A sprite's pixel
size, its scale convention and its origin are correct only together, and nothing
in a PNG records the convention — so the registry declares it, and
`callsites.py` resolves each blit call
site syntactically and `validate` compares `scale`, `tint` and, where an anchor is
determined, the origin.

Resolution is deliberately total-or-nothing. There is no dataflow analysis: a
sprite chosen from a lookup table (`resId`, `phaseSprite`) or an
origin computed from the drawn object's own dimensions resolves to nothing, and
is reported as **unresolved** rather than counted as agreement. How far each check
reaches is printed by `validate` itself, and is not copied here: its `registry OK:` line
counts the entries whose `contentBox` was checked against the PNG, `anchors:` the anchors
determined, `variants:` the variant groups compared with the shipped bytes, and
`call-site check:` the sprites whose scale and tint, and whose origin, were compared with
the code.

```bash
cd tools/assets && python -m paperscrape_assets validate
```

The rest is not a shortfall to be papered over: an origin is `placement - anchor`
with both unknown, so it fixes an anchor only for a sprite that *is* an object
rather than a part of one: a part is placed by the piece it belongs to; the
`person_*` sprites at hand-tuned constants outside the anchoring system entirely.

See `tools/assets/README.md` for the authoring conventions and the commands.

---

## 6. Animation systems

| System | Mechanism |
|---|---|
| Parallax | `continuousScrollAccum` (`Double`) + optional home-screen swipe offset → `scrollProgress` (`Float`) → per-layer multiplier. The celestial body is the one exception: it takes the two inputs separately and bounds the result — see §3, *The sky layer*. |
| Object idle motion | `sin(elapsedSeconds × k + perObjectPhase)`. |
| Cars | Per-runtime `progress` advanced by `deltaSeconds × speedFraction`, wrapped with an off-screen buffer. |
| People | Four group slots, each a group of one to three, walking a whole tile per loop at their row's speed (`SceneTime.cycle`); a 4-frame walk cycle stepped by elapsed time. |
| Precipitation / leaves | Stateless: each candidate's phase re-derived from `elapsedSeconds` every frame. |
| Fireworks / sleigh | Self-contained effect classes with their own timers; the fireworks' show clock runs only while they are on, and their randomness, the sleigh's and the Horseman's come from `SceneRandom.source`. |
| Shooting stars | Stateless: which star, when and where are pure functions of the scene clock (`ShootingStars` in `StarField.kt`). |
| Day/night | `SunPositionCalculator` produces a normalised `DayPhase`; every colour is a blend between a day and a night value by `dayBlend`. |

**Time base:** scene time is `SceneTime`, a `@JvmInline value class` wrapping a
`Double` (so it compiles to a bare `double` — no allocation on the per-frame
path). It is **bounded at the point of use, not at the accumulator**: `sinAt`,
`cycle`, `cycleOf` and `frameIndex` each do their arithmetic in double precision
and narrow to `Float` only *after* the operation that bounds the result.

There is deliberately **no wrap period**. Sinusoidal consumers would tolerate one
(every rate in the renderer is a multiple of `0.05`, so `40π` would work), but
the linear-cycle consumers — cloud drift, precipitation fall, bird drift, lake
decorations — derive their rate from a per-candidate random value, so no period
can be a whole number of cycles for all of them. Any global wrap would make every
cloud, raindrop, bird and leaf jump at the wrap instant.

`scrollProgress` is a `Double` and is never narrowed directly. Each layer's shift
goes through `wrappedScrollShift`, which multiplies and wraps in `Double` and
narrows only the wrapped result. Wrapping `scrollProgress` itself is impossible
for the same reason: every layer applies a different parallax factor and the
user-set `parallaxStrength` is continuous over `0.5..2`: the slider's range
(`WallpaperSettings.PARALLAX_STRENGTH_MIN..PARALLAX_STRENGTH_MAX`), and what a read of the store or of a backup gives,
a value outside taken to the nearer limit and one not finite to the fallback (`WallpaperSettings.keptParallaxStrength`,
decision 162; `ParallaxStrengthWithinLimitsTest`).

---

## 7. Persistence

One DataStore Preferences instance per file:

- `paperscrape_prefs` — `WallpaperPrefs`, all user settings, exposed as
  `settingsFlow: Flow<WallpaperSettings>`.
- `paperscrape_custom_themes` — `CustomThemeStore`, custom themes and built-in
  overrides, serialised as JSON.
- `paperscrape_update_prefs` — `UpdatePrefs`, the update snooze, the last notified tag and
  the moment GitHub's limit lifts (`update_limited_until_millis`).
- `paperscrape_update_reply` — `UpdatePrefs`, GitHub's last reply to an update check, kept apart so
  the small file the snooze lives in does not have to parse it.

And two plain files, not DataStores. `files/scene_state.txt` — `SceneState`, the scene's seed and position (decision 148),
`seed=` and `position=` a line each, read once a process with a limit of 4 096 characters, written whole to a temporary
file and renamed by its own thread, only when its text would change. `files/scene_streets.txt` — `SceneStreets`, the
buildings on the streets of the last 16 themes (decision 169), written the same way by the same thread: `seed=`, then a line
a theme. Neither is in the backup nor in a theme's file.

Both the Compose UI and the wallpaper engine collect the same flows, which is
what makes settings apply live without a restart.

**An engine draws nothing until both stores have answered**
(`FirstFrameGate`). It is built from a fresh install's settings -- Sunset, the real
hour -- because the reads are asynchronous and the renderer exists as soon as the
surface does, so drawing at once would show Sunset before the user's theme.
The render thread is told it may draw
only once the first settings and the first saved themes have been queued to it --
it drains its queue again after seeing that, so the first frame carries them -- or
after a 2 s backstop, for a store that never answers.

No flow operators are used: there is no `debounce`, `conflate`, `sample` or
`distinctUntilChanged` in the project. None is needed, because the write path
itself does not fire per drag tick — see below.

### Continuous controls, and what is not one

A slider is right for a value with few positions and no name — a density, a strength, a count of
days. It is wrong for a value the user already knows: the two
ends of a calendar window as sliders over all 366 month-days would be, on the reference device,
**366 positions across a 632-pixel control, 1.7 pixels per day**. A fingertip selects a week there,
not a date. They are typed (`ui/DateEntry.kt`), and Easter's two **lengths** — nought to seven
days, eight positions on the same track — are sliders, which is the distinction rather than a
compromise.

**Every** `Slider` call site goes through `PreferenceSlider`, which holds the
in-flight value in local Compose state for the duration of the drag and writes
to DataStore **once**, from `onValueChangeFinished`, and only when what the write comes
back as (`storedAs`) differs from the stored value. To count the call sites, run
`grep -rhoE 'PreferenceSlider\(|SettingsSliderRow\(' app/src/main/kotlin`
and subtract the two declarations. Value captions are rendered by the same composable from the
displayed value, so they stay live during a drag without any write.

The handover between the local value and the persisted value arriving back
through the flow is in `SliderDragState` — pure functions, no Compose or
Android types, so it is unit tested directly. The local value is held until the
persisted value matches what the write comes back as -- the committed value, or what the slider's `storedAs` makes of it
for a value written transformed (the opening hours' quarter hour, *Sun/Cloud Height*'s fraction, *Fixed time*'s whole
hour) --, otherwise the thumb would snap back to a stale value for the frames between the finger lifting and the write
landing.

Text fields (custom location, hex colour, theme name) follow the same pattern
with an explicit Apply/OK commit; a theme's name takes 100 characters at most, a place's name or a key
4 096 (§4, "Backup and theme-share formats").

### The saved-themes document

The custom-theme JSON carries a **`schemaVersion`** field
(`CUSTOM_THEME_SCHEMA_VERSION` in `engine/CustomThemeData.kt`). Payloads written before
versioning existed have no such key and are read as version
`0` (`CUSTOM_THEME_SCHEMA_VERSION_LEGACY`); versions 0 and 1 describe the same
shape, so migrating between them is a no-op by construction and simply stamps
the version on next save.

`migrateCustomThemeJson` is the single registration point for future
migrations. Payloads from a *newer* schema than the running build understands
are read best-effort rather than rejected: refusing them would delete every
saved theme when a user installs an older APK over a newer one. The accepted
cost is that re-saving such a payload drops the fields the older build did not
understand.

`readCustomThemeDocument` reads the version with `optInt` and that default
(`CUSTOM_THEME_SCHEMA_VERSION_LEGACY`): a payload with no key is migrated from 0, and an entry of it that does not read
is kept at 0 (`CustomThemeDataJsonTest`).

Individual field reads remain defensive (`opt*` with defaults), so purely
additive changes still do not require a version bump.

**The document is read entry by entry, and an entry that fails is kept, not dropped**, so one
saved theme the reader cannot parse does not make the whole document
read as empty, and `CustomThemeStore.update`, which refuses to write over a document it cannot
read, does not drop every later edit. Each entry has its own `try`; one that fails travels in
`CustomThemeData.unreadable`, invisible to every screen and to the wallpaper, and `toJsonString`
writes it back **as the text it was stored as** into a top-level section, `unreadableEntries` --
each item `{"from", "key", "schemaVersion", "entry"}`, the entry verbatim. The text is found by a
strict scanner (`JsonSpans`), because `org.json` cannot hand back the text of a value it parsed and
re-serialising would change numbers and escapes. Every read retries each kept entry from the schema
it records and puts it back where it came from if it now reads and its place is free. The section
exists only while something is kept: a document with nothing unreadable carries no such section.
A document that is not JSON is unreadable as a whole and refused. **A backup carries the kept entries
too** (`unreadableThemes`, each the stored text as a JSON string), and a restore keeps the phone's own
(`AppBackup.themesWrittenOver`): a backup taken by a build that did not carry them would otherwise
delete the only copy.

`SceneTheme` overrides `equals`/`hashCode` on `id` alone, so two themes with the
same id but different colours compare equal. `CustomThemeRegistry.generation()`
exists as a counter to work around this.

---

## 8. Build system and CI

| Component | Version |
|---|---|
| Android Gradle Plugin | 9.5.3 |
| Gradle | 9.9.4 (wrapper jar SHA-256 matches the checksum Gradle publishes for 9.9.4; the distribution is pinned by `distributionSha256Sum` b2e94884… in `gradle-wrapper.properties`) |
| Kotlin Compose plugin | 2.5.0 |
| Kotlin | AGP built-in, driven by the Compose plugin version above -- 2.5.0 (the `org.jetbrains.kotlin.android` plugin is intentionally not applied) |
| `compileSdk` | 37.2 (`release(37) { minorApiLevel = 2 }`) |
| `targetSdk` | 37 |
| `minSdk` | 26 |
| Java compatibility | 17 |

**`compileSdk` is 37.2 and `targetSdk` 37**, and they are two settings doing two jobs.
`compileSdk 37.2` says only which `android.jar` the code links against; it is what
the Compose `1.13` line requires (a minor compile SDK of 37.1 or later in its AAR metadata) and
it changes nothing about how the app runs. **The platform's
behaviour gates read `targetSdk`**, so raising it is a change of its own, assessed against
each of the platform's behaviour changes, rather than a line moved with a dependency upgrade.
Lint's `OldTargetApi` would report a target that lags the compile SDK.

Dependencies are declared as hardcoded version strings; there is no Gradle
version catalog:
Compose BOM `2026.12.00` (`ui`, `ui-graphics`, `material3` and `material-icons-core`),
`core-ktx 1.20.0`, `lifecycle 2.11.1`, `activity-compose 1.13.1`,
`datastore-preferences 1.3.0`, `coroutines 1.11.0`. Nothing is on an alpha, beta or rc.
There is no `appcompat`, no `ui-tooling` (the project has no `@Preview`) and no
`material-icons-extended`: the icons the settings draw beyond the core set are
`ImageVector`s of the app's own in `ui/icons/` -- Material's paths copied from `material-icons-extended` 1.7.8, with
its licence (`Icons.Outlined.Terrain` there is `Icons.Outlined.Landscape`, the library's one path for both) -- and two
of the app's own drawings: *Birds*' swallow, drawn from a pose of the scene's own swallow by
`tools/assets/birds/build_birds.py` (`ui/icons/Swallow.kt`), and *Hills*' two hills, a stroked path (`ui/icons/Hills.kt`,
decision 161; `HillsIconTest`).

### Build types

Four, and the fourth is the one worth explaining.

| Build type | What it is |
|---|---|
| `release` | R8 on, resources shrunk, not debuggable. Signed only if the `PAPERSCRAPE_RELEASE_*` environment variables are present — deliberately left **unsigned and uninstallable** rather than silently falling back to something that looks shippable. This is what CI publishes. |
| `debug` | R8 off, debuggable, `.debug` application id suffix, signed with the committed `debug.keystore`. What the instrumented suite runs against. |
| `perf` | `initWith(release)` — so R8 and shrinking are on and it is not debuggable — with the debug signing config and the `.debug` suffix. **Committed**, and never published. |
| *(androidTest)* | Not a build type: the instrumented APK, built from `debug`. |

**Why `perf` exists.** A CPU figure has to be measured on something users would run. A
debug build is not that — a figure taken on it is a property of the debug build — and a real
release build cannot be signed on a development machine, because the release
key exists only on the maintainer's. `perf` is the intersection: release-like code, debug signature.

**Why it is committed.** So that two measurements of the same thing measure the same binary, and
no hand-written block can reach a release because someone forgot to delete it.

**What keeps committing it safe.** `BuildTypeDeclarationTest` pins the declared set of build types,
pins `perf` to `initWith(release)` + the debug signing config + `.debug` + `isDebuggable = false`,
and asserts that no workflow builds it.

### Workflows

`.github/workflows/android-build.yml`
- three checks, side by side on three runners, on a push to `main` or of a `v*` tag, a pull request to `main`, and a manual run
  (decision 151): `lint` (`./gradlew lint`), `test` (`./gradlew test --no-build-cache`, every unit test, its results
  never taken from Gradle's build cache (decision 168), in four processes on GitHub's runner
  -- `maxParallelForks` set in `app/build.gradle.kts` where `GITHUB_ACTIONS` is, one process here -- with its report uploaded
  on a failure; a run that finds no test fails) and `debug-apk` (`./gradlew assembleDebug`, uploaded as an artifact). A push
  waits for the longest of the three, not their sum. None sees release secrets, and none can write.
- `release` job, only on a pushed `v*` tag -- never on a merge to `main` -- and only after all three checks passed
  (`needs: [lint, test, debug-apk]`): before the build it
  validates the tag against `versionName` (not `versionCode`), fails if `release-notes/<tag>.md` is
  missing or empty, refuses to overwrite an existing release -- one `gh api --include` request for the
  release under the tag, and only an HTTP 404 lets it go on; any other answer or failure (the network,
  the token, GitHub) says nothing about whether the release exists and stops the job there, with
  `gh`'s message -- and checks the required secrets (passed to the
  scripts through `env:`); then it decodes the keystore to a runner temp path, builds a signed
  release APK, emits a SHA-256 checksum, produces a Sigstore build-provenance attestation, composes
  the body from `release-notes/<tag>.md`, and publishes. The app's *Update available* window shows that body
  without reading Markdown, so the note is plain text: a paragraph or a list item a line (decision 95). From v5.22 a note is
  in two parts (decision 131): a short part of at most six lines and 500 characters, then the whole note inside a
  `<details>` block with a `<summary>`; the step that checks the note exists refuses one from v5.22 on without that form,
  GitHub shows the long part closed, and the window shows each release's short part with a line that opens the whole note
  (`ReleaseNoteParts`, `SettingsScreen`'s `ReleaseNoteBlock`), the markup's lines taken out; a note published before shows
  its version and that line alone.
  Every checkout is made with
  `persist-credentials: false`.

There is **no other job**: CI runs no emulator, and **the instrumented tests are run on a phone
instead** — see *Testing* below.

The workflows set up a Temurin JDK 17, which builds
AGP 9.5.3 / Gradle 9.9.4; the wrapper jar matches the SHA-256 Gradle
publishes for 9.9.4 so wrapper validation passes, and `compileSdk 37.2`
is installed by each job before Gradle runs (the step "Install the Android platform the build compiles against", which
stops the job plainly if the platform is missing; the `ubuntu-24.04` image of 2026-11-22 already ships
`android-37.2` revision 2 beside `android-37.0` and `android-36`), and build-tools 36.0.0, which is what
AGP 9.5.3 selects by default. The five jobs of the two workflows -- the four above and
`dependency-submission.yml`'s -- name that image (`runs-on: ubuntu-24.04`), the
maintainer's *«Ubuntu 24»* (2026-10-18): `ubuntu-latest` moves to Ubuntu 26.04
between 2026-10-19 and 2026-11-19 (GitHub's announcement, `actions/runner-images#14748`), and the
Android SDK is the image's, not something a step installs -- the JDK and Gradle are fetched by
`setup-java` and the wrapper on any image, Gradle's distribution from the cache below when its key matches.

`.github/workflows/dependency-submission.yml`
- Submits the resolved dependency graph on push and weekly, feeding Dependabot
  alerts. Note: this raises alerts but does **not** open update PRs; there is no
  `dependabot.yml`.

All actions are pinned to full commit SHAs. `gradle/actions` (`setup-gradle` in every job, `dependency-submission`)
runs with `cache-provider: basic` (decision 168), the open-source cache, MIT-licensed, built on GitHub Actions' own cache:
the action's default cache is a commercial component under Gradle's own Terms of Use, and with the basic one it is not
loaded. It keeps `~/.gradle/caches` (the dependencies, the compiled build scripts, the transforms and Gradle's local
build cache) and `~/.gradle/wrapper`, under a key made from the build files, restored only when the key matches exactly;
only a run on the default branch writes an entry, at the end of the job and only when none exists for its key (an entry
is never overwritten), and the others (tags, pull requests) only read. With `org.gradle.caching=true`
(`gradle.properties`) a task whose inputs match an entry of that local build cache is taken from it, so the `test` job
leaves it out (`--no-build-cache`) and every unit test runs, every time, while the libraries still come from the cache.
`GradleActionsCacheTest` holds both.

### Dependency security

**The dependency graph this repository submits is the build's, not only the APK's.**
GitHub attributes every alert on it to
`settings.gradle.kts` -- a file that declares no dependency at all, only repositories. The
attribution is an artefact of how the workflow above reports: it submits the *resolved graph of
the build*, and GitHub labels the whole graph with the settings file. Reading the label as a
location will send you to the repository declarations and no further.

Most of that graph is the Android Gradle Plugin's own transitive closure. The
app's declared dependencies are androidx, Compose, DataStore and coroutines, plus JUnit and
`org.json` for tests. An alert on a build-time dependency is not fake -- this code runs on
developer machines and CI runners with the checkout in front of it -- but the severity of a
*shipped* vulnerability does not apply to it.

Versions are forced in two places that are easy to mistake for one. The root `build.gradle.kts`
forces the **plugin classpath**; `app/build.gradle.kts` forces this project's own configurations,
of which `androidLintTool` is the one that matters: a version lifted on the plugin classpath by
ordinary conflict resolution can survive there. **`buildEnvironment` alone cannot tell you a fix is
complete; `:app:dependencies` can.** The forced coordinates are Bouncy Castle's three jars, jose4j, jdom2,
commons-lang3, httpclient and Guava (`com.google.guava:guava`, which AGP and lint-gradle bring in four
versions and both blocks hold at `33.8.0-jre`); the APK carries no Guava, only the one-interface
`listenablefuture:1.0` artifact androidx asks for.

The check that says whether the graph is clean is not a document. Resolve the graph and scan every
coordinate it contains -- the OSV API answers unauthenticated, and the GitHub Advisory Database
is what it mirrors:

```bash
./gradlew --no-daemon buildEnvironment :app:dependencies
# then query https://api.osv.dev/v1/querybatch for each resolved group:artifact:version
```

**Gradle itself is not in that graph, and OSV does not answer for it**: its advisories are GitHub's, for the repository
`gradle/gradle` (`https://api.github.com/repos/gradle/gradle/security-advisories`), read before a Gradle is taken.

### Verified build

A build's result is an event, not a property of the tree, so no figure from one is written here;
this runs the build and its checks:

```bash
./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug
```

Two figures the build does not print plainly, and how to read them:

- **Kotlin compiler warnings.** The compiler prints them only for the files it compiles, so they
  are counted on a build from scratch:
  `./gradlew --no-daemon --rerun-tasks testDebugUnitTest compileDebugAndroidTestKotlin 2>&1 | grep -c '^w: '`.
  A warning that cannot be removed is suppressed
  at its line with the reason beside it — `WakeLatch`'s lock, which is a `java.lang.Object`
  because the render loop parks on its `wait`; the platform's deprecated trim levels in
  `RegistryAndTrimPolicyTest`, which the policy still receives below API 36; the slider and the masked key fields of the
  settings that Compose 1.13 marks deprecated (`PreferenceSlider`, the two API key fields), kept as they are by the
  maintainer's choice (decision 134) — so a warning that
  appears is a new one. Nothing fails the build on one.
- **Lint's severities.** The SARIF report files every finding as a warning; the XML
  and the HTML reports keep warnings and hints apart. What lint
  still reports is declared rather than silenced: the notices that a newer Gradle or a newer
  dependency exists, the signal to take a stable one at once (decision 134);
  `ConfigurationScreenWidthHeight` in `SettingsInsets.kt`, left
  as it is because the code was checked on an Android 16 phone (2026-09-28) and there is
  nothing measured wrong in it to change. What moves to a new phone is declared rather than
  left to a lint finding: nothing does
  (`res/xml/data_extraction_rules.xml`). The findings that are true of the
  code and not a defect of the project are suppressed where they are, each with its reason: at the
  line in Kotlin, the manifest and the build script, and by exact path in `app/lint.xml` for the
  people's un-suffixed bases and the picker's thumbnail.

### Testing

There are **two layers**, and the split is deliberate: what can be answered without a device is
answered without one.

**JVM tests** live in `app/src/test/kotlin/`, mirroring the main source package layout. They are
plain JVM tests: what they exercise calls no Android framework method, and where a class does
hold Android types the *testable half* is split out into one that does not — `IntLruSlots` under
`TintFilterCache`, `IntKeyLruSlots` under `GradientShaderCache`, `SpriteCacheIndex` under
`SpriteCache`, `SceneTransform` and `SceneShape` under the backends. **These are the tests CI
runs.**

**Instrumented tests** live in `app/src/androidTest/kotlin/` and need a device. **CI does
not run them** — see *Workflows* above — so they are run
locally, on the project's phone (there is no emulator), before every release. They are not optional and not decorative:
they are the only thing in the project that looks at a rendered frame.

The two tables below are a selection, not the whole suite: the JVM layer first, then the instrumented one.

| Test class | Covers |
|---|---|
| `CloudCoverageTest` | The coverage field (falloff shape, saturation, edge clamping, frame reset) and the rain-follows-cloud rule: no rain from clear sky, none with clouds hidden or at 0 %, overcast reproduces the full drop set, no drop displacement when cloud cover changes |
| `CandidateSystemTest` | The candidate-system invariants: determinism per theme, density-independent attributes, stability of survivors across density, monotonicity in both directions, independence from filtered-out candidates, effect decorrelation, the small-pool guarantee, and distribution quality |
| `MemoryPressurePolicyTest` | Trim-level mapping, including that `TRIM_MEMORY_UI_HIDDEN` never evicts despite its numeric value exceeding `TRIM_MEMORY_RUNNING_CRITICAL`; unknown-level handling; mirrored constants match the platform |
| `SpriteCacheIndexTest` | Cache bookkeeping: byte accounting, LRU eviction order, eviction to a byte budget, slot reuse, growth, repeated fill/release cycles |
| `SceneStateTest` | The scene's state (decision 148): a first start writes a new seed at position 0, twenty first starts twenty seeds, a later start goes on from the file, bad files read as none, a fixed seed writes nothing; the backup, the themes' files and the store never name it. |
| `SceneStateWrittenWhenChangedTest` | The scene's file is written only when it changes (decision 148): the same position twice is written once, another position or seed is written, 120 saves of a scene that does not move write nothing; the position read from the file is not written again, a file that reads the same but holds other text is written once; a write or a rename that fails is not counted; what is remembered is the seed and position written, not where the scene has gone meanwhile; `-0.0` and `0.0` are two positions, every NaN one. |
| `StreetBuildingsKeptTest` | The buildings a street shows stay the ones it showed (decisions 60 and 169): the process started again, another theme and back, the trees or the towers out, over twenty scenes; every building's number within its stretch's slots; the last sixteen themes kept; the file written only when a building changed, one of another scene or unreadable giving nothing. |
| `ThemeGoneTakesItsEditsTest`, `NightKeptApartFromTheDayTest` | Decision 43 through the store: a deleted theme takes its edits and the choice of it, a random theme's edits go when another is picked, an unknown chosen theme is Sunset; a density moved by day leaves the night's, a colour whose night follows the day is saved as it was set. |
| `SentencesSayWhatIsTrueTest`, `FinishedAnswersGoWhenLeftTest`, `WholeFileExportTest` | The percentages rounded, "1 day", the resets' and the imported theme's sentences; a finished answer of the update check gone once its page is left; an export written as the whole of the file, on a provider that knows "wt" and on one that does not. |
| `EndlessStretchesTest`, `EndlessFrontsTest`, `EndlessOverlapTest`, `EndlessNearRowTest` | The endless street (decisions 143, 144, 147): no two screens alike over 60 stretches of every built-in and three random themes, the points off any street's slots, two seeds two streets (the long count of 30 days with `PAPERSCRAPE_LONG_STRETCHES=1`, out of the CI); every front of the seven within decision 102's rule with the crowns drawn, above and below the road; nothing standing on another; the fallback counted. |
| `EndlessPrecisionTest`, `ParallaxStrengthKeepsStretchesTest`, `ParallaxStrengthWithinLimitsTest` | The scroll after 30 days, a year, 10 and 100 years at the fastest settings: the step, the copy number, the crest's seam, the state's round trip; a change of *Parallax strength* keeps the stretch on the screen and the shift; *Parallax strength* is read within 0.5 .. 2 from the store and from a backup, and the slider offers the same limits (decision 162). |
| `WrittenValuesReadToTheBitTest`, `SceneWithinItsControlsTest`, `SceneWithinItsControlsStoreTest`, `SceneWithinItsControlsCompletenessTest`, `SettingsWithinTheirControlsTest`, `ControlLimitsSharedTest`, `FixedHourReadAtTheHourTest`, `WeatherProviderReadAsThePageShowsTest`, `TextSettingsCutWhenReadTest`, `ReadAsWrittenGuardsTest`, `BirdColourCountTest` | Every number, switch and text of the files the releases wrote that the tests keep among their resources (backups, saved-theme stores, shared themes, saved streets and the 6.0's preference store) reads back with the same bits but a fixed hour off the whole hour, and the colours among them that are not opaque are the people's and the scarecrows'; a value outside a control, from a theme file, a backup, the saved themes (read once and followed) or the store, reads as the control writes it, one not finite in the store as the theme starts it; every number of a customization is kept within a control or read as written, never both; the settings' *Scroll speed*, coordinates, *Location* pair and holiday calendar, the fixed hour at the nearest whole hour, the provider as the page shows it, the place's label and the keys cut at `AppBackup.MAX_TEXT_SETTING_CHARS`, store and backup alike; a long theme name and a chosen theme that does not exist read as written; the birds' colour count of the factory customization and every built-in theme; the sliders and the fields state the readers' limits (decision 162). |
| `DeviceLocationKindReadAsThePageWritesTest` | The device's location kind reads as the page writes it, from the store and from a backup: an id the page never writes (`wifi`, `GPS` in capitals, ` gps` with a space) reads `network`, and a backup written again and the store a restore writes carry `network`; `network` and `gps` read the same, a backup without the key as the phone's (decision 162). |
| `EndlessDayChangesNothingTest`, `EndlessSavedThemesTest`, `EndlessShoreTest` | No file of the stretches reads the date, the same seed and stretch the same street, every street renderer endless (decision 146); the streets saved by the 5.12, the 5.13B and the 5.16-5.17 read, recognised and freed into stretches of their own (decision 150); the crest's lowest valley within its bound and the built-ins' shores (decision 137). |
| `SceneTimeTest` | Bounded time base: accumulation past the 12.14-day Float freeze point, range and smoothness of every helper at one-day/twelve-day/one-year uptime, cycle continuity across wraps, walk-frame ordering, absence of NaN/infinity |
| `SliderDragStateTest` | Slider drag handover: thumb tracks the finger, exactly one commit per drag, no commit when a drag returns to its origin, no snap-back while a write is in flight, correct ordering for two rapid drags; every slider of the settings pages that writes a transformed value (the opening hours' two, *Sun/Cloud Height* and *Fixed time*: four in the code) declares a `storedAs` naming the same transform |
| `FixedTimeWrittenAtTheHourTest` | The *Fixed time* slider writes and awaits the whole hour (`fixedHourAsTheSliderWrites`): the crumbs material3's set-progress hands it (6.9999995 for 7, 13.999999 for 14, 15.000001 for 15) are written whole, a whole hour with the same bits; the row stays as it is drawn, line for line, `SettingsSliderRow` passes `storedAs` and `PreferenceSlider` awaits what `storedAs` gives, shows it, and lets it go when the store reads it (its lines compared whole); an hour set from TalkBack comes back from the store as the slider awaits it, the label says it at once, and the same hour again writes nothing (decision 162). |
| `SceneCustomizationStructureTest` | Structural vs cosmetic classification for all 14 categories (the shops' and the public buildings' colours-only ones among them), the static/car separation that keeps cars running, and a reflection guard that fails if a new category is added without updating the comparison |
| `IntLruSlotsTest` | Bounded LRU slot allocation: capacity is never exceeded under a continuous stream of new keys, exact LRU eviction order, slot recycling, hot-key retention |
| `SceneObjectCullingTest` | Off-screen culling: no early clipping at either edge and continuous visibility while scrolling |
| `SceneObjectTileCullingTest` | Tile enumeration: bit-exact equality with the fixed three-copy loop over a sweep of more than 50 000 cases, agreement with a brute-force scan of offsets -40..+40, the `floor` start-offset contract, inclusive behaviour at both edges, exact tile boundaries, degenerate tile widths, out-of-range anchors, and that two copies of one object can never overlap |
| `CircleTableTest` | Every entry of the circle tables against the tessellation loop's own `cos`/`sin` expression, bit for bit, for every segment count from 8 to 64 |
| `SpriteEntryIndexTest` | The texture cache's hash lookup against a linear scan, on random tables through growth and clears |
| `WakeLatchTest` | The render thread's park with real threads: a wake before the park stops it, a wake during it ends it, 5 000 handovers with no timeout to rescue a lost one |
| `DayPhaseCacheTest`, `FirstFrameGateTest` | The engine's day phase equals a fresh compute over random input sequences; the first frame waits for both stores or the backstop, and is released once |
| `BarTerraceTest` | The bar's tables (decision 136): nobody appears or disappears but at the door and nobody jumps, the chairs emptied by walking in when the terrace goes out of use, in the rain and in the snow; the shop window's customer, one at each table's window in the rain, nobody while shut; a cut of the hour walks nobody; the tables on the side of the wall, a chair each side facing its table. |
| `StartingBuildingColoursTest` | The die of decision 53: a copy of a built-in starts from its colours, any other theme from the die, the same roll on the same ground, a roll that stands out from the hills and the mountains by night and by day. |
| `BuildingColourDiceStoreTest` | Through the store: new hills roll the die again for the die's colours and leave the user's; a reset rolls it on the hills there are now; a built-in theme rolls nothing. |
| `LakeParasolsTest` | The shore's parasols (decision 137): the shore rule against the stretches' bound, a group at every hump of every stretch, at its high point or down the slope, with a number of its own kept when the hills' scroll wraps, and the renderer's loop over the humps, the lake band laid out by the renderer's share, only Beach ships them on and Beach has a shore, nobody appears or vanishes or jumps, who comes dealt by the families' shares with the friend only beside a deckchair, the towels' share and the amount, the stays' and gaps' lengths. |
| `PaperGrainTest` | The paper grain (decision 2): its mean is the colour without it over a whole tile, its GPU copy wraps without a seam, the Canvas's grey is neutral on average. |
| `VehicleDeckTest` | The fleet's deck (decision 123): ten cards, every vehicle at every amount, never two of a special one, the order the seed's. |
| `SwallowFlightTest` | The swallows (decision 107): every crossing from beyond one edge to beyond the other, in the upper sky, a route of its own, the six poses, the scene's sky salt. |
| `RainToSnowTest` | *Turn rain to snow* (decision 140): the scene's and the forecast's rain read as snow with no lightning, the forecast's own snow and dry storm as they came, the renderer's two setters through the one rule, off in every theme, the exclusion with *Blood rain* in the rule, the store and a theme's file, and the settings' lines. |
| `GroundedPrecipitationTest` | The rain and snow on the ground (decision 138): every drop lands once, the far share by the ground's rows, the near ones between the street's top and the bottom in the order they are drawn; the chosen times; the far drops drawn after the hills, the near ones before each object of the street and of the near row, before the road, the rest after the sky's visitors (whole lines of the sources). |
| `BuildingDiceTest` | The dice: a slot keeps its roll while drawn and rolls again when it comes back, but on the endless street, where it shows what it showed (`keepOnReturn`, decision 145); the same history the same street; never a value on the screen while the catalogue has one free; half an hour of the twelve streets and their near rows forward and back on the BV6600's screen, the renderer's own numbering and cull, nothing changing on the screen, never two of the seven buildings alike, two houses alike only about the moments the screen holds more of a size than its shapes (printed theme by theme); the renderer's calls read as whole lines |
| `SceneRendererBuildsNoStreetTest`, `EngineDestroyRetiresStreetTest`, `EndlessStreetFieldsFirstTest` | The scene's renderer, made with `streetDrawnByStretches`, builds no street, neither when it is made nor at a settings change, while a stretch's renderer builds its own (decision 143); a destroyed engine's street is retired and asks the stretches' builder for nothing more; no field of `EndlessStreet` is declared after the `init` that hands the street to the builder. Read off the sources as whole lines. |
| `ParkedCarsUnsizedSurfaceTest` | `drawParkedCars` ends on a surface not yet sized, drawing no parked car while the street's period is not above 0, and draws both on a sized one (decision 124). |
| `CrownLeafStripTest` | The strip a tree's autumn leaves fall from is no wider than its crown is drawn, read off the shipped drawings (decision 156). |
| `SceneTransformResetTest` | `SceneTransform.reset` starts a frame from nothing: saves past the stack's depth left unrestored in one frame leave the next frame's restores their own. |
| `StorefrontStreetTest`, `StorefrontFrontVisibilityTest`, `SavedStreetFrontVisibilityTest`, `StorefrontDetailTest`, `StreetPlanMovesTest` | The places and the card's street of seven buildings in five places a street (on the endless street, five a stretch where they fall, decision 144): every deck of seven places holds the seven, no building twice in four places in a row, one anchor a street and every building the anchor of some; coming back into view rolls the street nothing new (no round is counted anywhere, the dice's frame starts only in the draw, and the scroll the copies are counted from only grows with the frames' time); the twelve streets scrolled for eight copies on three screen shapes, each copy numbered as the physical one, never more than four places on screen; how many buildings a screen shows; each of the seven keeps the 40 % rule and no trunk across in each place of every built-in street (with the trees, with the palms, and on Beach and Desert with the trees put back), and on the streets the 5.12 and the 5.13B saved once the loader has moved what it must, a moved place keeping its buildings' identities and saved where it was stored; the widths the planner reads re-measured off the PNGs; a detail of 2.4 units at 2 px or more in every place, and the floor that keeps a random theme's places there; only places and trees moved by the plan, each tree the one it was, the towers left v5.13B's |
| `PublicBuildingsPreferenceStoreTest`, `PublicBuildingsMigrationTest` | A preference store, a saved theme, a theme file and a backup written without the public buildings' block (as the 5.12 wrote them), read today: the shops' colours changed by hand carried to the public buildings, the shops' hours on found on in both groups, each reset its own group |
| `ShopPlanTableTest` | The generated plan is `planStreets`'s output to the bit, the places and the moved trees, and the twelve streets laid out from it are the planner's; on a mismatch it writes the table it should be |
| `ApkCachePruneTest` | An installed or older APK in the downloads folder is deleted, a newer one kept |
| `SunPositionCalculatorTest` | Day/night classification, `progress` and `dayBlend` contracts, the celestial arc, sunrise/sunset approximation (equinox day length, hemispheric asymmetry, polar clamping, longitude offset), moon phase cycling, and the clock reading, pinned against `Calendar` at tolerance `0f` across eight time zones, a year of non-hour-aligned samples, and pre-epoch instants |
| `SeasonalThemeRulesTest` | Computus against published Easter dates 1900–2100, the Sunday and 22 Mar–25 Apr invariants across 1900–2200, the label the settings show is the window's that picks the theme on the calendar handed in (a gap a user opened, a shortened Halloween), and no date from 2020 to 2035 throws |
| `SeasonalCalendarIdentityTest` | Transcribes the v5.0 table and walks it against the factory calendar for fifteen years, allowing exactly one difference — 1 March — and asserting it is present in every year and is `winter`→`spring`. Also that the factory calendar's four seasons cover every day of the year exactly once, 29 February included |
| `SeasonalCalendarStorageTest` | The calendar as a document: that the factory calendar stores nothing, that an edit back to a factory value stops being an override, the JSON round trip (wrapping spans and 29 February included), unreadable and partly-unknown documents falling back whole rather than in part, the same-tier overlap gate, Easter's exemption from it, and that a gap costs the day rather than breaking the calendar |
| `DeviceFixAtNotWrittenTest` | A device fix is saved with the moment the phone took it and nothing else, and a `device_fix_at` a store holds is neither read nor touched, through every write and a restored backup (decision 166). |
| `UpdateFromV60Test` | Who updates from the 6.0: a preference store, a backup, the saved-theme store and a shared theme written by the 6.0's own code, read by this release, every value as the 6.0 wrote it but the fixed hour, 7.5, read at the nearest whole hour, 8 (decision 162), and the store's `scene_day`, `scene_day_date` and `scene_month` left where the 6.0 left them (decision 148). |
| `PeopleClothesReadTheSettingsDateTest`, `CalendarRowSummaryTest`, `DateEntryWithoutZeroTest`, `HexColourFieldTest` | The People page asks *Winter clothes*' rule for the settings' date (decision 160); the line under *Holiday calendar* counts the days left with no season in words that agree (decision 158); a day or a month typed without its zero never reddens the date field (decision 157); the colour picker's *Hex* field moves the colour on six hexadecimal digits and on nothing else (decision 159). |
| `HillsIconTest` | *Hills*' icon is its own drawing, call for call and number for number, one stroke 2 units wide, and the *Mountains* row draws Material's outlined Terrain (decisions 107 and 161). |
| `GradleActionsCacheTest` | Every `gradle/actions` step of the workflows names `cache-provider: basic`, and the `test` job's Gradle command, and only that one, carries `--no-build-cache` (decision 168). |
| `CustomThemeDataJsonTest` | Serialisation round trips (including all built-in themes), schema versioning and legacy compatibility, and defensive parsing of corrupt input |
| `UnreadableSavedThemeTest` | One saved theme that cannot be read hides none of the others, an edit is applied rather than dropped, and the unreadable entry's text survives every write byte for byte; a kept entry comes back migrated from its own schema, never over a newer save; a document with nothing unreadable carries no section for it |
| `JsonSpansTest` | The strict scanner that finds an unreadable entry's own text, and that it refuses the syntax `org.json` tolerates rather than guessing |
| `SavedThemeNameTest` | "Rename" changes the name the user sees: a saved theme renamed by any earlier build is read with the name the user wrote last (its `name`, which the reader puts in `theme.displayName`), every screen's lookup (`ThemeCatalog.byId`) and an exported file get that name, the next write carries it in both places, and a theme never renamed is read and written byte for byte unchanged |
| `PreviewPrecipitationColourTest` | A gallery card's rain and snow take the wallpaper's own rule -- the night colour blended toward the day colour by the day blend -- so the two midnight cards, Halloween and New Year's Eve, and any card forced to night, rain in the night colours; a day card is unchanged |
| `SeatedArtworkFacingTest` | The premise of `drawSeatedOccupant`'s mirror, read off the PNGs: the adult seated heads carry their hair behind the eye axis, so the drawing looks toward +x. `OccupantFacingTest` on the device asserts the behaviour |
| `IntKeyLruSlotsTest` | The multi-component key table `GradientShaderCache` runs on: exactness (a difference in *any* of the five components, including the zero padding, must miss), the capacity bound under a continuous stream of new keys, exact LRU order, slot recycling, and that two floats one ULP apart are distinct keys |
| `SolarDayPublicationTest` | That three separately-published fields can be read half-updated — demonstrated deterministically with a barrier, and with the fields already `@Volatile`, so it is a statement about the shape and not about a missing annotation — and that one immutable snapshot behind one `@Volatile` cannot be, under the identical interleaving and under 200 000 unsynchronised sampled reads |
| `RoadVehicleGeometryTest` | The road/vehicle ratios measured from `SceneSpace`'s own constants: lanes about one vehicle apart, the carriageway between 1.5 and 4 car-heights deep, the fire engine fitting inside it, the strip symmetric about the lane pair, and a degenerate lane pair still painting a full-width road |
| `PreviewRendererAgreementTest` | That the gallery preview and the wallpaper place a tree's and a palm's parts identically, across every theme, and that every building the gallery draws is a deal `NeighbourhoodComposer` makes for its declared identity |
| `WeatherApiComProviderTest` | The second weather provider: every published condition code resolves, and resolves to the right *side* (frozen / liquid / thunder / obscuring) as judged against the official English text, walked from the committed `weather/weatherapi-conditions.json`; parsing of a full response, a sparse one, an error body and a snow code; and that a blank key makes no request |
| `WeatherProviderSelectionTest` | **That Open-Meteo is the default**, that the default needs no key, that an install which had chosen the removed provider falls back to it, and that switching provider disturbs no other weather setting |
| `HiddenWeatherCalendarTest`, `HiddenWeatherCalendarWiringTest` | The hidden hour's job is kept in the calendar only while Live Weather is on at the real time and PaperScrape is the wallpaper (decision 163): which outcomes of a run take it out and when the settings want it, on the JVM; the job's finish before its cancel, and the engine's cancel and put-back, on the sources as whole lines. |
| `HeldWeatherFileTest`, `WeatherFetchObservationTest` | The held answer's file holds exactly the entries spelt out and reads back as the answer kept, the showers and the snow each in its own entry and read back from it, a file of another schema or missing a part not read; a provider's fetch makes one thing of an answer for the three providers -- the observation, a malformed response, or the request's failure -- against a server on this machine. |

One non-obvious dependency: `org.json` ships inside the Android framework, so
under local unit tests it resolves against the *mockable* `android.jar` where
every method is stubbed. `testImplementation("org.json:json:…")` puts a real
implementation ahead of the stub on the unit test classpath. It is test-only
and never packaged; on device the app still uses the platform implementation.
Android's bundled `org.json` is Harmony-derived and not byte-identical to the
reference implementation, so these tests should not be treated as proof of
exotic edge-case parsing behaviour on device.

`testOptions.unitTests` enables full test logging so CI failures show assertion
messages and stack traces rather than only a path to a report that does not
survive the runner. `isReturnDefaultValues` is deliberately **not** enabled:
if a test needs a stubbed framework call, that indicates the class under test
has the wrong dependencies.

`SeasonalThemeRules.computeEasterSunday` is `internal` rather than `private`
solely so it can be asserted against known dates directly — testing it only
through `themeForDate` would not catch an off-by-one, since the Easter window
spans three days either side.

#### The instrumented layer

| Suite | Covers |
|---|---|
| `SceneGoldenTest` | Committed PNGs rendered through `CanvasSceneTarget` — the backend that ships, not a test double — and compared per pixel: a frame admits no pixel that differs beyond the per-channel tolerance (`SceneGolden.MAX_DIFFERING_FRACTION` is 0). `GoldenScene` describes each frame as data so that when one changes, "did the scene change or did the drawing change" is answerable, and `GoldenFocus` names the patch a golden is about: on a Canvas golden it names and does not gate (a frame that admits no differing pixel has none in any patch; a failure reports how many fall inside each), on a GL reference it is a gate of its own. Every Canvas PNG is asserted once: a second assertion of the same file at the same zero would fail and pass with the first. **Do not quote a count here** — `grep -rh 'SceneGolden\.assertMatches' app/src/androidTest --include='*.kt' \| grep -vc '^\s*\*'` counts the assertions, and **its answer is one too high**: `LightningPinTest` hands `assertMatches` a scene it must *reject*, which is how the guard is shown to run rather than merely to exist. Subtract it. |
| `GlSceneGoldenTest` | A few of the same scenes rendered through the shipped `GlSceneTarget` on an offscreen EGL pbuffer, configured exactly as `GlRenderThread` configures it, MSAA included. Three gates: against its own committed `gl-*.png`, against the Canvas golden (the claim that the two backends still draw the same picture), and **against a named region**. |
| `PrefsCorruptionRecoveryTest` | That a damaged preferences file costs that store its contents and nothing else, including across a process restart. |
| `UnreadableSavedThemeStoreTest` | The same three properties on the phone's own `org.json` and the real DataStore: the damaged entry's bytes are read back off the store's file after each of three edits |
| `SavedThemeRenameStoreTest` | The real `CustomThemeStore.renameCustomTheme` on DataStore and Android's `org.json`: the new name is what the gallery card and `ThemeCatalog.byId` read back, and it is the theme's `displayName` in the file; a theme renamed by an earlier build is read with its new name |
| `OccupantFacingTest` | Every occupant looks the way their vehicle travels, for four vehicle types in both directions: the direction read off two frames of the real `SceneObjectRenderer`, the artwork's facing off the adult seated heads' hair masks, and the bust's blit off the transform a matrix-keeping `SceneCanvas` records. Reversing the mirror turns it red |
| `LakeWaterlineOrderTest` | A frame of Beach at its factory settings, in a thunderstorm, on a 720x1440 surface, 80.37 s in -- walked up to at 30 fps through the real `PaperRenderer` and recorded as a draw sequence: the wave and the boat whose waterlines are nearer than the leaping dolphin's belly must be painted after it |
| `FixedDeckListener`, `FixedDeckTest` | The instrumented run's fleet deals from one seed (`SceneRandom.deckSeed`), installed by the test APK's manifest: a golden or a count compares frames with the same vehicles, rather than widening a tolerance; every test starts from the scene's seed at position 0, wherever the one before scrolled to (the place is kept in the process, decision 148); the test holds that the listener ran. |
| `FrameAllocationTest` | A steady frame allocates nothing: every built-in theme, rain, snow, a Live Weather storm, the busiest lake, the sleigh and the fireworks, 150 frames each after a warm-up, counted by ART, with a positive control for the counter |
| `EndlessOffScreenDoorwaysTest`, `EndlessJumpBackDoorwaysTest`, `EndlessBarWeatherTest`, `RebuiltListDoorwaysTest`, `DrawnRostersOnlyTest` | The stretches' hours (decisions 153 and 154), on scenes drawn by `StretchHours`: a stretch scrolled off and back, or put out of the ring by a jump and back, shows its doorways and bar tables where the clock says, and takes the rain and the snow while away; the bars' tables of every stretch empty in the rain and the snow at the frame it begins; a rebuilt list keeps whoever walks out of a tower walking; a house or a tower holds the rosters it is drawn with, and no other. |
| `HiddenWeatherJobCalendarTest` | The hidden hour's job goes in and out of the phone's own scheduler: `reconcile` puts it in, `cancel` takes it out, and the engine's `reconcile` puts nothing in while the package is not the wallpaper (decision 163). |
| `CityNullFieldsDeviceTest` | A geocoding field sent as JSON `null` is no text, on the phone's own `org.json`, where `optString` gives the word "null" (decision 165). |
| `PaintAlphaEquivalenceTest` | `setAlphaWithoutAllocating` leaves the paint as the platform's `setAlpha` does for all 256 values: colour, alpha, `colorLong` and the pixel drawn; `setColourWithAlpha` leaves it as the colour and then the platform's `setAlpha` do, on a fresh paint and on one reused |
| `CanvasGradientAllocationTest` | Records the full argument tuple of every gradient the real renderer asks for over 60 animated frames, and checks the cache builds one `Shader` per *distinct* gradient rather than one per request. |
| `TrafficGoldenTest` | That the traffic goldens actually contain traffic, measured off the finished frame by `VehiclePresence` rather than inferred, that both lanes are occupied, that the frame is bit-identical across two renders, and that three plausible traffic regressions each move more of the frame than the golden's own budget. |
| `TreeArtworkAlignmentTest` | That the winter tree's snow cap lands entirely on the crown, with no opaque pixel of it off the crown. An assertion about the *artwork*, which nothing else checks. |
| `SkyWaterGoldenTest` | `waterline-worst-theme`, the one PNG it owns: the theme whose sky and water are closest, where only the struck waterline separates them. The clouds, the birds and the water of the other scenes are held by the whole frame of `day` and `lake-busy`, which admits no differing pixel. |
| `LakeDrawCallTest` | Counts every primitive the real renderer asks for, through the real `SceneCanvas`, with the water on and with it off. The difference is the water's own per-frame cost, measured rather than estimated. |

**`GoldenScene.warmUpFrames`.** A car's `progress` starts negative and only
advances inside `SceneObjectRenderer.update(deltaSeconds)`, so a golden drawn as one frame with
`deltaSeconds = 0` could never contain one. The traffic scenes
warm up `SharedGoldenScenes.TRAFFIC_WARM_UP_FRAMES` (thirteen seconds at 30 fps, the count chosen by measuring vehicle coverage from
0 to 600 frames) before the frame that is compared, which puts vehicles in the band with none clipped
by a frame edge. Warm-up is deterministic because the clock and the delta are pure inputs.

**The exception is a storm.** The lightning timer is the
only unseeded `Random` in the renderer, and `updateLightning` leaves it alone unless a storm is
active, so a storm warmed up over many frames can draw a strike's full-screen veil on the compared
frame and fail by the entire frame. The rule is
`GoldenScene.requireDeterministicLightning`, run by both harnesses before they render, and a scene
that needs to warm a storm up says so with `GoldenScene.pinLightning`, which clears
`PaperRenderer.lightningStrikesEnabled` **for that render alone**. The wallpaper's own lightning is
untouched: nothing in `src/main` writes that flag.

**The wall clock is pinned too.** A golden
is a claim that a frame is a function of the scene written beside it, and everything the harness
pins it pins by *passing* — theme, customisation, scene clock, day phase, scroll, lightning. The
time of day has to arrive the same way:
the moon's phase travels in `SunPositionCalculator.DayPhase.moonPhase`, the
wallpaper service fills it in from the real moon, and a caller that names none gets
`SunPositionCalculator.FIXED_MOON_PHASE`. Two checks keep it there:
`SceneGolden.assertReproducesOverTime` renders every Canvas golden a second time with the device's
wall clock moved 191 days (`DeviceClock`, through `cmd alarm set-time`) and requires the two frames
to be identical pixel for pixel, and `RenderPathReadsNoWallClockTest` refuses a clock read anywhere on
the render path -- every file of the `engine` package except the three that hand the
clock in (the wallpaper service and its two calendars), plus the card painter `ui/ThemePreview.kt`
-- and in `SunPositionCalculator.compute`. The
behavioural one is the one that catches a leak; the source rule is what covers a leak in a theme or
a weather no golden renders.

**The GL region gate exists because the whole-frame gates provably could
not see one class of regression.** Driver-to-driver disagreement is *spread* — it is anti-aliased
edges, and there are edges everywhere — while a regression in one effect is *concentrated*. Divided
by the whole frame the two are indistinguishable; divided by the effect's own bounding box they are
two orders of magnitude apart. Measured inside the sun's glow at a channel delta of 4: two
genuinely different GL drivers differ by 0.051%, reducing the glow's triangle fan to a triangle
differs by 7.02%, and halving its intensity by 2.71%. Both of those pass every whole-frame gate.
The limit is 0.50%. See `GlGolden.Tolerance` for the full table.

### Environment requirements

Building requires a full JDK (17 recommended, matching CI), the Android SDK
with platform 37.2 (Android 17) and build-tools 36, and network access to Google
Maven and Maven Central. Platform 37.2 is what `compileSdk` links against;
build-tools stays at 36.0.0, which is what AGP 9.5.3 selects by default. `README.md`'s *Build*
section has the minimal setup.

**A phone is also required to release**, because the instrumented layer above is not run by CI and
a release is not verified without it. The project's is a Blackview BV6600 (PowerVR GE8320, Android
10), and the committed GL references are that driver's: `GlGolden.EdgeDisplacement`
keeps the figures of the drivers before it. A second GPU is a second driver — the region
thresholds were set by measuring the same frame under two, and that comparison is the only way to
tell a driver difference from a regression.

---

## 9. Known architectural weaknesses

Recorded here so they are not rediscovered from scratch. **Each is kept as it is, by
decision**: none is visible on the phone, and working on one is new work.

1. **Partial source pipeline for assets.** `tools/assets/` gives part
   of the sprites an SVG source and a deterministic rasterisation path; the rest
   are written by a generator with no SVG of its own (the people's layers, the
   neighbourhood); none is its own source any more. `validate`'s first line counts both
   (`registry OK: … entries, … with an SVG source, … recorded as gaps`). What
   remains is the hand-tuned anchors of the parts and the people, which block nothing.
   Every sprite without an SVG is
   written by a committed generator, which its registry entry names
   (`tools/generate_people_layers.py` or `tools/assets/buildings/build_neighbourhood.py`).
2. **More than one metric, and two sprite conventions.** The ground plane has one model,
   `SceneSpace`, but the lake keeps its own metric and the sky's bodies, the birds and the fireworks
   are composed for legibility (the sleigh flies in the sky, sized against the people); and sprites are authored in two scale conventions
   (`SCENE_UNITS`, `CANVAS_PIXELS`) that nothing in a PNG records. Each sprite's convention is
   declared in `tools/assets/sources/sprites.json`, and `validate` checks every call site it can
   resolve against it.
10. **Test coverage is narrow in one place.** The JVM suite
    covers the pure deterministic logic, and the instrumented layer observes rendered frames on
    both backends: the Canvas goldens and the GL references.
    No test runs the engine itself or the Compose UI: `PaperWallpaperService`, with its surface and
    visibility callbacks and its loops, and the screens cannot be unit tested without being
    decoupled from `Canvas` and `Context` first. Their rules are extracted into pure objects that
    are tested (`GlLifecyclePolicy`, `LiveWeatherSchedule`, `SolarDaySchedule`), their call sites are pinned by reading the source, and the instrumented suite runs whole on the test phone before every release.
    The preferences layer is reached: `WallpaperPrefs` takes its DataStore in an internal
    constructor (the app's public one passes the process's store), so the preference reader and
    its writers run on the JVM over a scratch file (`PalmsPreferenceStoreTest`, `ResetsDoWhatTheySayTest`),
    and the instrumented layer runs the real stores on the phone.
    The settings screens' *derivations* are pure and
    unit-tested (`SettingsUiModel`, and `MoonPhaseControlTest` for the Halloween override), and the
    call sites that consume them are pinned by reading the source, because there is no
    `createComposeRule` in this tree and nothing composes a screen in a test. **No composable is
    rendered by any test**.
    The preview/renderer sprite-offset agreement is
    pinned for the trees, the palms and the buildings; the rest is
    left to `ThemePreviewTruthTest`, which holds the gallery card's families, order
    and water to the scene.
11. **The atlas cannot reclaim space.** The skyline packer (§3)
    has no way to free a single entry; it is only ever added to, and reset
    wholesale. It also fills in first-draw order, so drawings past the page's room push the
    *later* sprites out to standalone textures, a draw call each where the draw order crosses them. **The page is
    2048 x 4096 where the device takes it, 2048 x 2048 elsewhere** (decision 170): textures up to 4096, `highp` in the
    fragment shaders for the page's last rows, and the memory given (`GlTextureAtlas.pageHeights`, `largestSide`,
    `ensureTexture`; `GlAtlasPageTest`). A sprite is uploaded at the detail level its drawn size asks for, so a larger
    screen fills more of the page. `GlAtlasOccupancyTest` holds the entries outside the page to none, two ways: a sweep of
    one frame a theme at 360 x 800 with everything on -- the people at their fullest, *Distant houses* at 100 %, Santa's
    sleigh and the Horseman in flight, Halloween whole -- and **a long use** (`GlGolden.longUse`) at 360 x 800, 720 x 1440, 1080 x 2340 and
    1440 x 3200: forty stretches of Christmas, then the twelve themes in turn, six stretches each by day and at night,
    then the sweep. Measured on the BV6600 on 2026-12-25: none outside at any of the four, one draw call in
    every frame, and 858, 2 652, 3 194 and 3 708 rows of the 4 096. At 1440 x 3200 that leaves 388: a theme or a drawing added
    is measured there.
    **With the 2048 x 2048 page** the same long use left 217, 269 and 321 drawings outside at 720, 1080 and 1440 px of
    width. That the page overflowed on large screens was known and accepted (decision 142, on the measurements of
    2026-12-15); what it costs after a change of theme was measured on 2026-12-25, and is in decision 170. On a device that keeps the square page they stand.
12. **Each engine has its own EGL context**, so the picker's preview engine and the
    live engine do not share textures the way they share `SpriteCache`'s bitmaps.
    Measured on the BV6600 on 2026-12-25 (the debug build, 720 x 1440, one run): `dumpsys meminfo`'s GL memory for the
    process reads 49.2 MB with the wallpaper's engine alone, 59.3 MB with the settings screen in front, 96.1 MB with the
    picker's preview open over it (reached from there), and 59.4 MB back on the home screen with the settings screen's own
    memory still held: the second engine is about 37 MB of GL memory, its own atlas page above all, and only while the
    picker's preview is open. With the 2048 x 2048 page the same four read 33.0, 43.6, 63.4 and 43.5 MB.
13. **No localisation.** Almost every UI string is a literal in Compose rather than a
    `strings.xml` entry, and the app is English-only by decision;
    `grep -rc stringResource app/src/main --include='*.kt'` counts, file by file, the ones read through `stringResource`.
14. **A framework Material 1 theme under the Material 3 one.** The Compose colour
    scheme is the full Material 3 scheme (`ui/theme/PaperScrapeTheme.kt`, `LightColors`),
    but `themes.xml` still inherits from a framework Material 1 theme. No visible effect is
    known.
