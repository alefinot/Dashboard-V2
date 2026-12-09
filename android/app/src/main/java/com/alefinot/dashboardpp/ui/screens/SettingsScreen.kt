package com.alefinot.dashboardpp.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alefinot.dashboardpp.R
import com.alefinot.dashboardpp.storage.AppRoot
import com.alefinot.dashboardpp.storage.StorageCopy
import com.alefinot.dashboardpp.service.TripLogService
import com.alefinot.dashboardpp.trips.RecorderSettings
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import com.alefinot.dashboardpp.ui.components.HudAccordion
import com.alefinot.dashboardpp.ui.components.HudAccordionBody
import com.alefinot.dashboardpp.ui.components.HudAccordionHeader
import com.alefinot.dashboardpp.ui.components.HudBanner
import com.alefinot.dashboardpp.ui.components.HudButton
import com.alefinot.dashboardpp.ui.components.HudButtonStyle
import com.alefinot.dashboardpp.ui.components.HudConfirmDialog
import com.alefinot.dashboardpp.ui.components.HudGlyphSize
import com.alefinot.dashboardpp.ui.components.HudIcons
import com.alefinot.dashboardpp.ui.components.HudInput
import com.alefinot.dashboardpp.ui.components.HudInputStyle
import com.alefinot.dashboardpp.ui.components.HudPage
import com.alefinot.dashboardpp.ui.components.HudPageHeader
import com.alefinot.dashboardpp.ui.components.HudSelectMenu
import com.alefinot.dashboardpp.ui.components.HudSlider
import com.alefinot.dashboardpp.ui.components.HudToggle
import com.alefinot.dashboardpp.ui.components.hudBytes
import com.alefinot.dashboardpp.ui.components.hudPage
import com.alefinot.dashboardpp.ui.map.MapStylePref
import com.alefinot.dashboardpp.ui.map.MapStyles
import com.alefinot.dashboardpp.ui.map.OsmdroidSetup
import com.alefinot.dashboardpp.ui.screens.settings.SettingsLayout
import com.alefinot.dashboardpp.ui.theme.GraphicsProfiles
import com.alefinot.dashboardpp.ui.theme.GraphicsRuntime
import com.alefinot.dashboardpp.ui.theme.HudColors
import com.alefinot.dashboardpp.ui.theme.HudRadius
import com.alefinot.dashboardpp.ui.theme.HudBrushes
import com.alefinot.dashboardpp.ui.theme.HudeCfgLive
import com.alefinot.dashboardpp.ui.theme.HudeCfgNote
import com.alefinot.dashboardpp.ui.theme.HudeFormLabel
import com.alefinot.dashboardpp.ui.theme.HudeHeading
import com.alefinot.dashboardpp.ui.theme.HudePerfLabel
import com.alefinot.dashboardpp.ui.theme.HudePerfValue
import com.alefinot.dashboardpp.ui.theme.hudCard
import com.alefinot.dashboardpp.viewmodel.ConnectionViewModel
import com.alefinot.dashboardpp.viewmodel.TripsViewModel
import com.alefinot.dashboardpp.weather.CityFallback
import com.alefinot.dashboardpp.weather.Place
import com.alefinot.dashboardpp.weather.PlaceLanguages
import com.alefinot.dashboardpp.weather.PlaceNames
import com.alefinot.dashboardpp.weather.PositionSource
import com.alefinot.dashboardpp.weather.WeatherCoordinator
import com.alefinot.dashboardpp.weather.WeatherRuntime
import com.alefinot.dashboardpp.weather.WeatherSettings
import com.alefinot.dashboardpp.weather.WeatherStatus
import com.alefinot.dashboardpp.weather.WeatherWriter

/**
 * The "APP SETTINGS" tab — controls that apply to the Android app itself. The unit's own
 * configuration (its rows, save / reboot / factory reset) is on the dashboard settings page
 * next door, and is not duplicated here.
 *
 * This is a tab, not an overlay: nothing to dismiss and no back handler to
 * install. It is also the settings page when there is no device, which is the point
 * of the nullable [unit]: the trip files, the motion switch and the storage figures
 * belong to the phone, so they stay readable and editable offline. Only the lines
 * that describe a device go quiet - the unit's name and the firmware. The vehicle page is
 * where a device is forgotten now: a card is a vehicle, not an address, and deleting
 * one needs the name on the screen to confirm it.
 *
 * Since 2026-11-15 the page is organised like the dashboard settings page next door:
 * every block below the identity cards is a `details` accordion with a badge and a
 * chevron, and [SettingsLayout.tapOpen]'s rule applies - one open at a time, tapping
 * the open header closes it. That rule is the whole reason the settings page reads
 * well on a phone, and it earns the same keep here.
 *
 * The six groups, in the order an owner meets them (the 2026-11-30 layout, which also
 * folded the old Getting Started card into General): **General** - when the app
 * appears, whether the tour comes up, whether it moves; **Always On** - everything
 * that keeps the app following the car with no window open, and the three system
 * grants the phone has to hand over for it; **Trips & Storage** - whether a drive is
 * recorded, where its files go, and what is already in there; **Live Map** - the
 * ground, the rail's tour, and how hard the route line is drawn; **Weather Feed** -
 * what the phone pushes to the unit; and **Updates** last, so nobody scrolls past a
 * flash by accident. Inside a group, [GroupHead]s name the parts — the same small cyan
 * labels the page already used over its storage and drive blocks, now given to every
 * part, so an open card can be scanned by name instead of read top to bottom. Each row states
 * itself as well: the sentence that used to explain every switch is gone (2026-11-30), which is
 * also what let a row shrink to the height of a finger.
 */
@Composable
fun SettingsScreen(
    vm: ConnectionViewModel,
    unit: String?,
    version: String?,
    /** True while a Bluetooth link is up — the firmware card installs only over one. */
    connected: Boolean,
    trips: TripsViewModel,
) {
    val context = LocalContext.current
    var storageLine by remember { mutableStateOf("") }
    /** One-line answer from the Always On card's autostart button. */
    var backgroundLine by remember { mutableStateOf("") }
    var showConfirmClear by remember { mutableStateOf(false) }
    val settings = remember { RecorderSettings(context) }
    val scope = rememberCoroutineScope()
    val recordingEnabled by settings.recordingEnabled
        .collectAsStateWithLifecycle(initialValue = true)
    val backgroundOn by settings.backgroundEnabled
        .collectAsStateWithLifecycle(initialValue = true)
    val motionOn by settings.motionEnabled.collectAsStateWithLifecycle(initialValue = true)
    // The graphics profile and its four forced knobs. The profile is the app's own dial
    // (it changes nothing on the unit) and resolves in ui/theme/Graphics.kt; each knob is
    // tri-state — the key's **absence** is the answer "follow the profile", which is what
    // a row nobody has touched reads as. The rows below show the effective value, so they
    // read the runtime's resolved quality rather than the store's raw rows.
    val graphicsProfileId by settings.graphicsProfile
        .collectAsStateWithLifecycle(initialValue = GraphicsProfiles.ID_AUTO)
    val chosenGraphics = remember(graphicsProfileId) {
        GraphicsProfiles.ALL.firstOrNull { it.id == graphicsProfileId } ?: GraphicsProfiles.ALL.first()
    }
    val gfxShadows by settings.gfxShadows.collectAsStateWithLifecycle(initialValue = null)
    val gfxGlides by settings.gfxGlides.collectAsStateWithLifecycle(initialValue = null)
    val gfxCharts by settings.gfxCharts.collectAsStateWithLifecycle(initialValue = null)
    val gfxChrome by settings.gfxChrome.collectAsStateWithLifecycle(initialValue = null)
    // The start tour's flag, read the other way round from what the row shows:
    // the store holds "hidden", the owner chooses "show at startup".
    val tutorialHidden by settings.tutorialHidden
        .collectAsStateWithLifecycle(initialValue = false)
    // The route quality slider. `routeDrag` holds the figure mid-drag: the store is only
    // written when the thumb is released, so a drag cannot rewrite the DataStore on every
    // frame, while the label beside the rail still follows the finger.
    val routeQuality by settings.routeQuality.collectAsStateWithLifecycle(initialValue = 100)
    var routeDrag by remember { mutableStateOf<Int?>(null) }
    // Whether a sealed drive's page may drop to a coarser route rung when the phone cannot hold
    // 20 fps (maintainer, 2026-11-24). Default on: the step only ever happens on a page that is
    // already too slow to read.
    val adaptiveQuality by settings.adaptiveQuality
        .collectAsStateWithLifecycle(initialValue = true)
    // The dashboard trip sync switch (App Settings → SYNC TRIP WITH DASHBOARD, default on):
    // START resets the dashboard's trip, and a dashboard reset starts a new app trip.
    val tripSyncOn by settings.tripSyncEnabled
        .collectAsStateWithLifecycle(initialValue = true)
    // The map ground. The store keeps an id and the catalogue resolves it — an id this build
    // does not know becomes the shipped default rather than an error, so removing a style
    // someday cannot break a phone that still has it stored.
    val mapStyleId by settings.mapStyle.collectAsStateWithLifecycle(initialValue = "")
    val chosenMapStyle = remember(mapStyleId) { MapStyles.byId(mapStyleId) }
    // Which grounds the Live page's rail mark steps through (maintainer, 2026-11-23: "the user
    // can select which of the various map styles cycle through when pressing the icon in the
    // live map"). An empty stored row means "never narrowed", so the rows below all show
    // checked — the owner's untouched state is a full cycle, not an empty one.
    val mapCycleIds by settings.mapCycle.collectAsStateWithLifecycle(initialValue = emptyList())
    val cycleShown = if (mapCycleIds.isEmpty()) MapStyles.ALL.map { it.id } else mapCycleIds
    var cycleLine by remember { mutableStateOf("") }
    var showConfirmTiles by remember { mutableStateOf(false) }
    var mapLine by remember { mutableStateOf("") }
    // The weather feed has its own store and its own coordinator: the switch and the
    // typed city are the owner's, the schedule belongs to the process-wide feed that the
    // link and the trip service are also waking (one schedule, or the unit gets two).
    val weatherSettings = remember { WeatherSettings(context) }
    val weatherFeed = remember { WeatherRuntime.coordinator(context) }
    val weatherOn by weatherSettings.enabled.collectAsStateWithLifecycle(initialValue = true)
    val weatherCity by weatherSettings.cityFallback
        .collectAsStateWithLifecycle(initialValue = CityFallback(null, null))
    val placeLang by weatherSettings.language
        .collectAsStateWithLifecycle(initialValue = PlaceLanguages.FALLBACK_TAG)
    val placeOptions = remember { PlaceLanguages.ALL }
    val weatherStatus by weatherFeed.status.collectAsStateWithLifecycle()
    // null means "not edited yet", which is what lets the field show the stored city
    // once the store has answered instead of starting out empty and staying that way.
    var cityEdit by remember { mutableStateOf<String?>(null) }
    var weatherLine by remember { mutableStateOf("") }
    /**
     * The places the last city search found, when it found more than one. Empty is the
     * normal state: it means the search settled the question (one answer, or none) and
     * there is nothing to choose. It holds **no** saved city — a search that comes back
     * ambiguous stores nothing, so the fallback the owner had before keeps feeding the
     * ladder while they decide.
     */
    var cityChoices by remember { mutableStateOf<List<Place>>(emptyList()) }
    // Hoisted out of the Updates body on 2026-11-15: an accordion body is only composed
    // while its group is open, so a note that lives inside one is wiped every time the
    // owner opens the group next door. The lines that report what a press did belong to
    // the page, not to the fold they happen to be printed under.
    var firmwareLine by remember { mutableStateOf("") }
    /** The one group this page holds open — the dashboard settings' tap rule. */
    var openGroup by remember { mutableStateOf<String?>(null) }
    val appVersion = remember {
        try {
            val app = context.applicationContext
            app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "?"
        } catch (e: Exception) {
            "?"
        }
    }
    // The Storage half of the Trips & Storage card reads the volume, and the answer has
    // to be re-read whenever the page comes back to the foreground: the grant is made on
    // a system page the card opens, and a card that latched the answer from its first
    // composition would go on telling the owner the folder is private after they granted
    // it, which is the one thing this card exists to tell them.
    var storageTick by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) storageTick++
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    // Null until the first read finishes, so the storage block arrives a frame late rather
    // than promising a folder the app has not confirmed. The read touches the volume (it
    // creates the folder it reports on, and asks the volume for free space) and so stays
    // off the main thread.
    var storage by remember { mutableStateOf<StorageSnapshot?>(null) }
    // The card counts with the Trips index, so the index is the thing that has to be fresh.
    // Two effects, because they answer different questions: this one asks the volume again the
    // moment the page is opened or the app comes back to it - the owner may have spent that
    // time deleting a drive in a file manager, or granting storage, which moves the files -
    // and the one below rebuilds the card from whatever that look publishes.
    LaunchedEffect(storageTick) { trips.refresh() }
    val tripCounts by trips.tripCounts.collectAsStateWithLifecycle()
    LaunchedEffect(storageTick, tripCounts) {
        storage = withContext(Dispatchers.IO) { StorageSnapshot.of(context, vm, trips) }
    }
    // Android 8.1 through 10: there, the ordinary runtime permission is what makes Documents
    // writable at all, and this is the page the owner is standing on if the dialog at launch
    // went unanswered or was declined. From Android 11 nothing like it can be asked - All
    // files access is a special access and no code can bring its page up for them, only hand
    // them the page.
    val legacyStorageAsk = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { storageTick++ }
    Column(
        Modifier.hudPage()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = HudPage.Gutter)
            .padding(top = 10.dp, bottom = 24.dp),
    ) {
        // The page's h2 in its gradient, centred. The `.ip-banner` pill that used to sit under
        // it ("app 1.2.0 · <unit name>") is gone — the same two facts already stand in the
        // UNIT / FIRMWARE / APP cards a hand's width below, and the owner asked for the
        // duplicate off the header.
        HudPageHeader(title = "App Settings")
        Spacer(Modifier.height(16.dp))

        // What the app is talking to, as three cards across the page's grid. They were one
        // card with three stacked label/value pairs, which put the value under the label it
        // belongs to only after a scroll; across the column they read at a glance. Since
        // 2026-11-30 they are also tinted with the link: a cyan edge and value is "a unit
        // answers", the amber NOT LINKED is the same fact the Live page shows — the two
        // surfaces cannot disagree quietly about whether anything is connected.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            IdCard(
                "UNIT", unit ?: "NOT LINKED", Modifier.weight(1f),
                accent = if (connected) HudColors.Cyan else HudColors.Amber,
            )
            IdCard(
                "FIRMWARE", version ?: "—", Modifier.weight(1f),
                accent = if (connected) HudColors.Cyan else null,
            )
            IdCard("APP", appVersion, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))

        // ── General ──────────────────────────────────────────────────────
        // The app's own dials. It took over the Getting Started card on 2026-11-30: that
        // card's two rows were start behaviour — *when does the tour come up*, *how do I
        // see it again* — and MOTION, the look of every screen in the app, sat three
        // cards away under trips. The tour itself (the floating cards) lives over the
        // whole shell, drawn by DashboardRoot, and the row below is the one place the
        // `tutorial_hidden` flag can be put back after the tour's own switch has flagged
        // it — which is why the button works whatever the switch says: asking by hand is
        // never a refusal.
        GroupCard(
            title = "General",
            badge = R.drawable.ic_app_general,
            open = openGroup == "general",
            onToggle = { openGroup = SettingsLayout.tapOpen(openGroup, "general") },
        ) {
            GroupHead("STARTUP")
            Spacer(Modifier.height(6.dp))
            ToggleRow(
                label = "SHOW AT STARTUP",
                on = !tutorialHidden,
                toggleLabel = "show the start tour at startup",
            ) { on -> scope.launch { settings.setTutorialHidden(!on) } }
            Spacer(Modifier.height(8.dp))
            HudButton(
                "SHOW START TUTORIAL",
                modifier = Modifier.fillMaxWidth(),
                style = HudButtonStyle.SECONDARY,
                glyph = HudIcons.Play,
            ) { TutorialHolder.request() }

            Spacer(Modifier.height(16.dp))
            GroupHead("APPEARANCE")
            Spacer(Modifier.height(6.dp))
            // The switch moved here out of Trips & Storage (2026-11-30): page transitions
            // and animated gauges are the app's look, a fact no drive ever had to do with.
            // MOTION stays authoritative for entrances and slides; the graphics profile
            // below does not write `motion_enabled` and never touches this row.
            ToggleRow(
                label = "MOTION",
                on = motionOn,
                toggleLabel = "motion",
            ) { on -> scope.launch { settings.setMotionEnabled(on) } }

            Spacer(Modifier.height(16.dp))
            GroupHead("GRAPHICS")
            Spacer(Modifier.height(4.dp))
            // The app's drawing quality (maintainer, 2026-12-09: smooth on low-end
            // hardware without sacrificing quality on high-end). One profile answers for
            // every surface, and the four rows under it force one cost centre each on
            // top — the effective value is what the app draws with, profile or override,
            // so the switch never lies about what is on screen. AUTO's note carries the
            // one sentence the ladder needs: full quality until the frame clock says
            // otherwise, and the rung it reached is kept across profile switches.
            HudSelectMenu(
                triggerLabel = chosenGraphics.label,
                items = GraphicsProfiles.ALL,
                label = { it.label },
                isSelected = { it.id == chosenGraphics.id },
                onPick = { picked -> scope.launch { settings.setGraphicsProfile(picked.id) } },
            )
            Spacer(Modifier.height(8.dp))
            Text(chosenGraphics.note, color = HudColors.TextDim, style = HudeCfgNote())
            Spacer(Modifier.height(10.dp))
            OverrideRow(
                label = "GLASS EFFECTS",
                forced = gfxShadows != null,
                on = GraphicsRuntime.quality.shadows,
                toggleLabel = "glass effects",
                onToggle = { on -> scope.launch { settings.setGfxShadows(on) } },
                onFollow = { scope.launch { settings.setGfxShadows(null) } },
            )
            Spacer(Modifier.height(8.dp))
            OverrideRow(
                label = "FIGURE GLIDE",
                forced = gfxGlides != null,
                on = GraphicsRuntime.quality.glides,
                toggleLabel = "figure glide",
                onToggle = { on -> scope.launch { settings.setGfxGlides(on) } },
                onFollow = { scope.launch { settings.setGfxGlides(null) } },
            )
            Spacer(Modifier.height(8.dp))
            OverrideRow(
                label = "CHART DETAIL",
                forced = gfxCharts != null,
                on = GraphicsRuntime.quality.charts,
                toggleLabel = "chart detail",
                onToggle = { on -> scope.launch { settings.setGfxCharts(on) } },
                onFollow = { scope.launch { settings.setGfxCharts(null) } },
            )
            Spacer(Modifier.height(8.dp))
            OverrideRow(
                label = "MAP WASH",
                forced = gfxChrome != null,
                on = GraphicsRuntime.quality.chrome,
                toggleLabel = "map wash",
                onToggle = { on -> scope.launch { settings.setGfxChrome(on) } },
                onFollow = { scope.launch { settings.setGfxChrome(null) } },
            )
        }

        // ── Always on ────────────────────────────────────────────────────
        // The companion half of the app (background link plan, 2026-11-26): the link, the
        // recorder and the weather feed with no window open, and back on their own after a
        // reboot. It is a card of its own because it is the only part of the app the phone
        // itself can veto - three times, on three different system pages, none of them this
        // one - and an owner who does not know that reads a silent week as a broken app. So the
        // card is the switch, then the three grants it needs, each with its own status line. The
        // prose that used to explain the mode around them went on 2026-11-30; the amber warning
        // above the grants is the one line that stays, because it is the one that can go away.
        GroupCard(
            title = "Always On",
            badge = R.drawable.ic_app_background,
            open = openGroup == "background",
            onToggle = { openGroup = SettingsLayout.tapOpen(openGroup, "background") },
        ) {
            // `storageTick` is this page's "came back from the system" tick (it exists for
            // the storage card, which has the same problem: a grant made on a page the card
            // opened). The three answers below are read the same way for the same reason -
            // a card that latched them would go on asking for a permission it now has.
            val exempt = remember(storageTick) { BackgroundPermissions.batteryExempt(context) }
            val notifOk = remember(storageTick) { BackgroundPermissions.notificationsAllowed(context) }
            val batteryPromptDone by settings.batteryPromptShown
                .collectAsStateWithLifecycle(initialValue = true)
            ToggleRow(
                label = "FOLLOW THE CAR IN THE BACKGROUND",
                on = backgroundOn,
                toggleLabel = "follow the car in the background",
            ) { on ->
                scope.launch {
                    settings.setBackgroundEnabled(on)
                    if (on) {
                        // Turning the mode on is the owner's explicit act for every card, so
                        // it is also the one thing that clears a manual DISCONNECT: the
                        // latch says "not this unit while you are away", not "never".
                        settings.clearAllPauses()
                        TripLogService.ensure(context)
                    } else {
                        // And off is off, drive included: the lane that writes trip files is
                        // the thing being switched off, not something that keeps going.
                        TripLogService.disable(context)
                    }
                }
            }
            // The sentence a first week needs, shown once, before the owner has had a reason
            // to look for it. It disappears the moment they press the battery button, because
            // at that point the answer is either yes or visibly not.
            if (backgroundOn && !exempt && !batteryPromptDone) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "This phone is still allowed to put the app to sleep. The first button " +
                        "below is what stops it.",
                    color = HudColors.Amber,
                    style = HudeCfgNote(),
                )
                Spacer(Modifier.height(8.dp))
            }

            // The three asks, named as what they are: the switch above saves the wish, and
            // only these grants make the phone let it happen. (Head added 2026-11-30, with
            // the card's rows grouped like every other card's.)
            GroupHead("REQUIRED FROM THE PHONE")
            Spacer(Modifier.height(6.dp))
            GrantRow(
                label = "BATTERY",
                ok = exempt,
                okLine = "Always-on: Android will not put the app to sleep.",
                needLine = "Restricted: Android may freeze the app any time the screen is off, " +
                    "which is how a drive loses its start.",
                buttonLabel = "ALLOW ALWAYS-ON BATTERY",
                onTap = {
                    scope.launch { settings.setBatteryPromptShown() }
                    BackgroundPermissions.askBatteryExemption(context)
                },
            )
            Spacer(Modifier.height(12.dp))
            GrantRow(
                label = "NOTIFICATION",
                ok = notifOk,
                okLine = "Allowed: the ongoing notification explains why the app is running.",
                needLine = "Blocked: a foreground service with no notification is the one thing " +
                    "Android tears down most reliably.",
                buttonLabel = "OPEN NOTIFICATION SETTINGS",
                onTap = { BackgroundPermissions.openNotificationSettings(context) },
            )
            Spacer(Modifier.height(12.dp))
            // No status, because there is nothing to read: MIUI's autostart switch is not an
            // Android permission, and the only ways to query it are reflection into Xiaomi's
            // own provider or guessing. The card says what to look for instead of pretending.
            GrantRow(
                label = "AUTOSTART (XIAOMI)",
                ok = null,
                okLine = "",
                needLine = "On MIUI and HyperOS the security app decides whether a stopped app " +
                    "may start at all, and no API can read that switch. Open the list and make " +
                    "sure Dashboard++ is allowed - without it, nothing happens after a reboot.",
                buttonLabel = "OPEN AUTOSTART LIST",
                onTap = {
                    if (!BackgroundPermissions.openAutoStartPage(context)) {
                        backgroundLine = "This phone has no autostart page this app can open. " +
                            "The app's info page is the fallback."
                        BackgroundPermissions.openAppDetails(context)
                    }
                },
            )
            if (backgroundLine.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(backgroundLine, color = HudColors.TextMuted, style = HudeCfgNote())
            }
        }

        // ── Trips & Storage ──────────────────────────────────────────────
        // One dropdown, because the three questions are one story: is the drive being
        // recorded, where does it go, and what is already in there. They used to be
        // three cards - the switches, the folder, and the actions over the files - and
        // the folder answer, the one that decides whether a drive can be found in a
        // file manager at all, sat under its own heading at the far end of the page.
        // The page's switches live on short tiles inside a named part of a card, not on bare
        // rows whose label is at the left edge of the screen and whose switch is at the right
        // one, and since 2026-11-30 without the sentence that used to explain each of them: the
        // head above says which part they belong to, the label says what the switch does.
        GroupCard(
            title = "Trips & Storage",
            badge = R.drawable.ic_app_trips,
            open = openGroup == "trips",
            onToggle = { openGroup = SettingsLayout.tapOpen(openGroup, "trips") },
        ) {
            GroupHead("RECORDING")
            Spacer(Modifier.height(6.dp))
            // Only START writes this switch (2.0.7/180): ending a drive is a decision about
            // the one that just finished, while this row decides what the next connection
            // does - so the STOP that turned it off was switching off the next ride.
            ToggleRow(
                label = "AUTO-START ON CONNECT",
                on = recordingEnabled,
                toggleLabel = "auto-start on connect",
            ) { on ->
                scope.launch {
                    settings.setRecordingEnabled(on)
                    // The switch is a preference first and a service second: offline
                    // there is nothing to sample, so turning it on saves the intent for
                    // the next connection instead of starting a recorder with no device
                    // behind it. Whose drives they are travels with the start command,
                    // because the recorder cannot ask the dashboard that.
                    if (on) {
                        val owner = vm.recorderTarget()
                        if (owner != null) {
                            TripLogService.start(
                                context, owner.deviceKey, owner.vehicleId,
                                owner.vehicleName, owner.eff,
                            )
                        }
                    } else {
                        TripLogService.stop(context)
                    }
                    // Then the garage rule, which since the always-on lane (2026-11-26) also
                    // owns the standby half: recording switched off with no drive open means
                    // nothing is left for the lane to do, and switching it on with a link
                    // gives it a job. Off mid-drive is deliberately not a stop - `reconsider`
                    // never seals a drive it did not open.
                    TripLogService.reconsider(context)
                }
            }
            Spacer(Modifier.height(8.dp))
            // One switch for both directions (maintainer, 2026-11-25): START resets the
            // dashboard's trip, and the dashboard's own reset (GPIO25 or RESET TRIP) starts
            // a new app trip. Reopening the app is not a reset - the recorded drive
            // continues where it left, which is the half this switch deliberately does not
            // touch.
            ToggleRow(
                label = "SYNC TRIP WITH DASHBOARD",
                on = tripSyncOn,
                toggleLabel = "trip sync with the dashboard",
            ) { on -> scope.launch { settings.setTripSyncEnabled(on) } }

            Spacer(Modifier.height(16.dp))
            // ROUTE QUALITY and AUTO QUALITY moved to the Live Map card on 2026-11-30:
            // they decide how hard the phone draws the line, not what the drive stores -
            // and this card's three parts are the recorder, the folder and the files.
            GroupHead("STORAGE")
            Spacer(Modifier.height(8.dp))
            val snap = storage
            if (snap == null) {
                // Not a guess and not a spinner: this block's whole job is naming a
                // folder, and the folder has not finished being confirmed yet.
                Text(
                    "reading the storage folder\u2026",
                    color = HudColors.TextDim,
                    style = HudeCfgNote(),
                )
            } else {
                StorageSection(
                    snapshot = snap,
                    onGrant = {
                        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) {
                            legacyStorageAsk.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        } else {
                            openStorageGrantScreen(context)
                        }
                    },
                )
            }

            Spacer(Modifier.height(16.dp))
            GroupHead("RECORDED DRIVES")
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudButton(
                    "STORAGE & FILES",
                    modifier = Modifier.weight(1f),
                    style = HudButtonStyle.SECONDARY,
                    glyph = HudIcons.Cog,
                ) {
                    storageLine = hudBytes(trips.storageBytes.value) + " recorded · " +
                        trips.rows.value.size + " trip files"
                }
                // The page never asks by turning one button into two: `confirmDialog()`
                // puts a modal box over the screen, and the only ways out are its two
                // buttons or Escape. Same here - and deleting every recorded drive is
                // exactly the kind of action that should not be one careless tap deep.
                HudButton(
                    "DELETE ALL TRIPS",
                    modifier = Modifier.weight(1f),
                    style = HudButtonStyle.DANGER,
                    glyph = HudIcons.Bin,
                ) { showConfirmClear = true }
            }
            if (storageLine.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(storageLine, color = HudColors.TextMuted, style = HudeCfgLive())
            }
        }

        // ── Live map ─────────────────────────────────────────────────────
        GroupCard(
            title = "Live Map",
            badge = R.drawable.ic_app_map,
            open = openGroup == "map",
            onToggle = { openGroup = SettingsLayout.tapOpen(openGroup, "map") },
        ) {
            // What the drive is drawn on. The choice is the app's own (it changes no setting
            // on the dashboard and travels with no trip file), and one choice answers for
            // every map the app draws: the Live page, the recording row's thumbnail and a
            // sealed drive's detail page.
            //
            // Every ground here is served without a key. CARTO's dark basemap would suit this
            // palette better than anything on the list and is gone as a keyless option — since
            // 25 September 2026 it answers a keyless request with a watermark placeholder — and
            // a key cannot live in this repository (AGENTS rule 21). The same note is written
            // where the list itself is, in ui/map/MapStyles.kt.
            GroupHead("MAP GROUND")
            Spacer(Modifier.height(4.dp))
            HudSelectMenu(
                triggerLabel = chosenMapStyle.label,
                items = MapStyles.ALL,
                label = { it.label },
                isSelected = { it.id == chosenMapStyle.id },
                onPick = { picked ->
                    scope.launch {
                        settings.setMapStyle(picked.id)
                        // The mirror, as well as the store: the Live page's map is composed
                        // behind this page, and it should change while the owner watches.
                        MapStylePref.set(picked.id)
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
            // The provider's credit, in settings as well as on the map: the tile policies ask
            // for the attribution where the tiles are seen, and the map's own chip is the
            // small print of a surface the owner can also hide behind a shelf.
            Text(chosenMapStyle.credit, color = HudColors.TextDim, style = HudeCfgNote())

            Spacer(Modifier.height(14.dp))
            // The rail's tour, chosen here (2026-11-23). The rows stay in the catalogue's order
            // whatever order the taps made it in — `MapStyles.cycleFrom` walks the catalogue,
            // and a tour that reordered with each tap would train nobody. Tapping a row is the
            // whole control: no separate "apply", the store write lands the way the picker's
            // does, and the Live page behind this accordion reads the same row.
            GroupHead("RAIL CYCLE")
            Spacer(Modifier.height(4.dp))
            MapStyles.ALL.forEach { style ->
                val checked = style.id in cycleShown
                // One flip for both targets: the row and the switch share it, so a tap anywhere
                // on the line lands the same write.
                val flip: (Boolean) -> Unit = { on ->
                    val next = if (on) cycleShown + style.id else cycleShown - style.id
                    if (next.isEmpty()) {
                        // The last ground cannot leave the tour: a rail with nothing to
                        // step to is a dead mark on a moving map, and a silent no-op
                        // would read as a broken switch — so the row says why.
                        cycleLine = "The rail needs at least one ground to step through."
                    } else {
                        cycleLine = ""
                        scope.launch {
                            settings.setMapCycle(
                                // Catalogue order, not tap order — see above.
                                MapStyles.ALL.filter { it.id in next.toSet() }
                                    .map { it.id },
                            )
                        }
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { flip(!checked) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        style.label,
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                        color = if (checked) HudColors.TextPrimary else HudColors.TextDim,
                        style = HudeCfgNote(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    HudToggle(on = checked, label = "cycle ${style.label}", onToggle = flip)
                }
            }
            if (cycleLine.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(cycleLine, color = HudColors.TextMuted, style = HudeCfgLive())
            }
            Spacer(Modifier.height(14.dp))
            // How hard the route line is drawn (maintainer, 2026-11-19: "make it go full
            // quality up to 10000km at max quality"). It moved here from Trips & Storage
            // on 2026-11-30 because it belongs with the thing it draws. It touches nothing
            // that is written down: every trip file holds every fix, and a sealed drive's
            // detail page draws from the file. The store is written on release, not per
            // frame - the drag lives in `routeDrag` until the thumb lifts.
            GroupHead("RENDERING")
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "ROUTE QUALITY",
                    color = HudColors.Cyan,
                    style = HudeFormLabel(),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "${routeDrag ?: routeQuality} %",
                    color = HudColors.TextPrimary,
                    style = HudePerfValue(),
                )
            }
            HudSlider(
                value = (routeDrag ?: routeQuality).toFloat(),
                onValueChange = { routeDrag = it.toInt() },
                valueRange = 0f..100f,
                steps = 19,
                onValueChangeFinished = {
                    val dragged = routeDrag
                    if (dragged != null && dragged != routeQuality) {
                        scope.launch { settings.setRouteQuality(dragged) }
                    }
                    routeDrag = null
                },
            )

            Spacer(Modifier.height(8.dp))
            // The safety net under the slider above, and a separate switch because the two answer
            // different questions: the slider sets how much the *live* line keeps, this decides
            // whether a *recorded* drive steps down when the phone cannot draw it (maintainer,
            // 2026-11-24). It never writes to a trip file: the route is thinned for the screen.
            ToggleRow(
                label = "AUTO QUALITY",
                on = adaptiveQuality,
                toggleLabel = "automatic route quality",
            ) { on -> scope.launch { settings.setAdaptiveQuality(on) } }

            Spacer(Modifier.height(14.dp))
            // The cache is one folder per ground (the tile file name starts with the source's
            // own name), so the imagery a owner tried once and abandoned is not waiting behind
            // the street map they went back to. Deleting what is on screen is safe — the view
            // keeps the tiles it is drawing in memory.
            HudButton(
                "CLEAR TILE CACHE",
                glyph = HudIcons.Bin,
            ) { showConfirmTiles = true }
            if (mapLine.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(mapLine, color = HudColors.TextMuted, style = HudeCfgLive())
            }
        }

        // ── Weather feed ─────────────────────────────────────────────────
        GroupCard(
            title = "Weather Feed",
            badge = R.drawable.ic_app_weather,
            open = openGroup == "weather",
            onToggle = { openGroup = SettingsLayout.tapOpen(openGroup, "weather") },
        ) {
            ToggleRow(
                label = "PUSH WEATHER",
                on = weatherOn,
                toggleLabel = "push weather",
            ) { on -> scope.launch { weatherSettings.setEnabled(on) } }
            Spacer(Modifier.height(8.dp))
            // The card's two forced pushes, split by which position they fetch for:
            // REFRESH asks the unit where the car is, PUSH NOW (below) uses the city field
            // above it. Neither waits for the 5-minute schedule, and neither falls back to
            // the other's position — a button that names a source delivers that source or
            // says plainly why it could not.
            HudButton(
                "REFRESH",
                modifier = Modifier.fillMaxWidth(),
                style = HudButtonStyle.SECONDARY,
                enabled = weatherStatus.unitKey != null,
                glyph = HudIcons.Reset,
            ) {
                val key = weatherStatus.unitKey ?: return@HudButton
                scope.launch { weatherFeed.refresh(key) }
            }
            Spacer(Modifier.height(12.dp))
            // Place names, both providers, in one choice. The language is what makes the
            // gazetteer *find* the place the owner typed — "Roma" in English answers with
            // the country Romania, in Italian it answers with Rome — and it also renames
            // the label the unit's panel prints, because the reverse lookup is asked in the
            // same tongue. Only languages whose names the panel's font can draw are offered
            // (see PlaceLanguages), so this row cannot produce a name the dash cannot show.
            GroupHead("PLACE LANGUAGE")
            Spacer(Modifier.height(4.dp))
            HudSelectMenu(
                triggerLabel = PlaceLanguages.endonymOf(placeLang),
                items = placeOptions,
                label = { it.endonym },
                isSelected = { it.tag == placeLang },
                onPick = { picked ->
                    scope.launch {
                        weatherLine = applyPlaceLanguage(
                            picked.tag, weatherFeed, weatherSettings, weatherCity,
                        )
                        cityChoices = emptyList()
                    }
                },
            )
            Spacer(Modifier.height(12.dp))
            GroupHead("FALLBACK CITY")
            Spacer(Modifier.height(4.dp))
            HudInput(
                value = cityEdit ?: (weatherCity.typed ?: ""),
                onValueChange = { cityEdit = it },
                modifier = Modifier.fillMaxWidth(),
                style = HudInputStyle.BARE,
                placeholder = "Used when the unit has no GPS fix",
                onDone = {
                    val typed = cityEdit ?: weatherCity.typed
                    scope.launch {
                        val found = searchWeatherCity(typed, weatherFeed, weatherSettings)
                        weatherLine = found.line
                        cityChoices = found.choices
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudButton(
                    "SAVE CITY",
                    modifier = Modifier.weight(1f),
                    style = HudButtonStyle.SECONDARY,
                    glyph = HudIcons.Check,
                ) {
                    val typed = cityEdit ?: weatherCity.typed
                    scope.launch {
                        val found = searchWeatherCity(typed, weatherFeed, weatherSettings)
                        weatherLine = found.line
                        cityChoices = found.choices
                    }
                }
                HudButton(
                    "PUSH NOW",
                    modifier = Modifier.weight(1f),
                    enabled = weatherStatus.unitKey != null,
                    glyph = HudIcons.Flush,
                ) {
                    val key = weatherStatus.unitKey ?: return@HudButton
                    scope.launch { weatherFeed.pushNow(key) }
                }
            }
            // The gazetteer's answer to a name is a list, and for an ambiguous one the app
            // used to take the top row and store it — which is how the maintainer's phone
            // came to hold the centre of Romania under the word "Roma". Nothing is stored
            // from here until the owner taps a row.
            if (cityChoices.size > 1) {
                Spacer(Modifier.height(8.dp))
                HudSelectMenu(
                    triggerLabel = "PICK THE ONE YOU MEAN",
                    items = cityChoices,
                    label = { placeChoiceLabel(it) },
                    isSelected = { it == weatherCity.place },
                    onPick = { chosen ->
                        val typed = cityEdit ?: weatherCity.typed
                        scope.launch {
                            weatherSettings.setCity(typed?.trim(), chosen)
                            weatherLine = "Fallback: ${placeLabel(chosen)}"
                            cityChoices = emptyList()
                        }
                    },
                    menuModifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(weatherStatusLine(weatherStatus), color = HudColors.TextMuted, style = HudeCfgLive())
            weatherStatus.note?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, color = HudColors.Amber, style = HudeCfgNote())
            }
            if (weatherLine.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(weatherLine, color = HudColors.TextMuted, style = HudeCfgNote())
            }
            Spacer(Modifier.height(8.dp))
            // Both providers' terms ask for credit and for the app to say who it is, and
            // BigDataCloud's free reverse endpoint refuses a call made from a server or a
            // non-browser client, so the names here are the two that are actually called.
            Text(
                "Weather: Open-Meteo.com \u00b7 places: OpenStreetMap",
                color = HudColors.TextDim,
                style = HudeCfgNote(),
            )
        }

        // ── Updates ──────────────────────────────────────────────────────
        // One dropdown, two targets: the unit's firmware and this app's own APK. They
        // merged on 2026-11-11 because they answer one question - *what is newer than
        // what I am running, and how does it get in?* - and every half kept its own
        // honesty sentence: the spare-slot promise above the firmware buttons, the
        // in-place-and-keeps-data promise above the app ones. A failed press on either
        // half changes nothing on either device. It sits last since 2026-11-30, the
        // mirror of why it sat first on 2026-11-25: a flash is the one action on this
        // page nobody should reach by a careless scroll past the switches.
        GroupCard(
            title = "Updates",
            badge = R.drawable.ic_app_updates,
            open = openGroup == "updates",
            onToggle = { openGroup = SettingsLayout.tapOpen(openGroup, "updates") },
        ) {
            GroupHead("FIRMWARE")
            Spacer(Modifier.height(6.dp))
            FirmwareUpdateControl(
                unitVersion = version,
                linked = connected,
                onNote = { firmwareLine = it },
            )
            if (firmwareLine.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(firmwareLine, color = HudColors.TextMuted, style = HudeCfgNote())
            }

            Spacer(Modifier.height(16.dp))
            // The phone updating the phone. Same GitHub lane as the half above,
            // different receiver: the installer runs on this device, so this half works
            // with nothing linked, and the newest release is all it offers — the
            // installer refuses downgrades, so offering them would be a button built
            // to fail.
            GroupHead("APP")
            Spacer(Modifier.height(6.dp))
            AppUpdateControl(installed = appVersion)
        }

        Spacer(Modifier.height(8.dp))
        Text(
            "Dashboard++ by @ale.finot",
            color = HudColors.Cyan,
            style = HudeFormLabel(),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        // No connect, no search, no address box, no forget: a device belongs to a
        // vehicle, so every one of those actions sits on the vehicle page's card and
        // nowhere else. What is left here are the app's own switches, which work
        // whether or not a dashboard is on the network.
    }

    if (showConfirmClear) {
        HudConfirmDialog(
            message = "Delete every recorded trip? A drive still being recorded is kept.",
            confirmLabel = "DELETE ALL",
            confirmStyle = HudButtonStyle.DANGER,
            // Rule 7 holds inside the dialog too: destroy wears the bin.
            confirmGlyph = HudIcons.Bin,
            onConfirm = {
                trips.deleteAll()
                storageLine = "All recorded trips removed."
                showConfirmClear = false
            },
            onDismiss = { showConfirmClear = false },
        )
    }

    if (showConfirmTiles) {
        HudConfirmDialog(
            message = "Delete every cached map tile? The drives and their routes are untouched; " +
                "the ground is simply drawn again from its tile server the next time it is seen.",
            confirmLabel = "CLEAR CACHE",
            // Rule 7 again: destroy wears the bin, even when what it destroys re-downloads.
            confirmGlyph = HudIcons.Bin,
            onConfirm = {
                // Bytes, because the store is one database, not a folder of images: the old
                // sentence counted FILES and reported a 27.4 MB cache as "2 cached tiles"
                // (bench, 2026-11-21).
                val freed = OsmdroidSetup.clearTileCache()
                mapLine = if (freed == 0L) "The tile cache was already empty."
                else "Cleared ${hudBytes(freed)} of cached tiles."
                showConfirmTiles = false
            },
            onDismiss = { showConfirmTiles = false },
        )
    }
    }

/**
 * One label/value pair as its own `.card`: the page's `.perf-label` over `.perf-value`.
 *
 * The three of them used to be stacked inside one card, so "UNIT" sat above "MOTOSBU" above
 * "FIRMWARE" above the version, and reading the app's own number meant scrolling past two
 * other facts. Across the column they are one line each.
 *
 * [accent] is the link's colour, worn by the value and, softened, by the card's edge:
 * cyan when a unit answers, amber when the card has to say NOT LINKED out loud, and the
 * ordinary hairline for a fact that has nothing to do with the link — the APP version is
 * true whatever the radio does.
 */
@Composable
private fun IdCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accent: Color? = null,
) {
    Column(
        modifier.hudCard(
            borderColor = accent?.copy(alpha = 0.35f) ?: HudColors.CardHairline,
        ).padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(label, color = HudColors.TextMuted, style = HudePerfLabel())
        Spacer(Modifier.height(4.dp))
        Text(
            value,
            color = accent ?: HudColors.TextPrimary,
            style = HudePerfValue(),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * What the Storage card reports, read off the volume in one pass.
 *
 * A snapshot rather than four calls made from the composition: the folder check
 * creates the folder it reports on, `StatFs` asks the volume for its free space, and
 * the car count is a first read of the garage — none of which belongs on the UI
 * thread of a page that recomposes every time a switch on it moves.
 *
 * [tripFiles] counts the files inside the folder the card names, and [otherTripFiles] the
 * drives the Trips list shows from the other root. They are kept apart because the card's
 * headline names exactly one folder: an install that has been through a grant holds files in
 * both, and one number spanning both sat under a path that held none of them (bench,
 * 2026-11-06, a tablet whose shared folder had just been created: `Documents/Dashboard++ ·
 * 5 trip files` over an empty folder).
 */
private class StorageSnapshot(
    val shared: Boolean,
    val tripFiles: Int,
    val otherTripFiles: Int,
    val otherTripFilesInOwnFolder: Boolean,
    val cars: Int,
    val freeBytes: Long,
) {
    companion object {
        /** Runs on the caller's dispatcher; the caller keeps it off the main thread. */
        suspend fun of(context: Context, vm: ConnectionViewModel, trips: TripsViewModel): StorageSnapshot {
            val shared = AppRoot.isSharedAvailable(context)
            val where = AppRoot.tripsDir(context)
            val counts = trips.tripCounts.value
            val strays = counts.elsewhere
            val free = try {
                val fs = StatFs(where.absolutePath)
                fs.availableBytes
            } catch (e: Exception) {
                // A volume that cannot answer for its free space still tells the owner
                // where the files are; the number is the part that is dropped.
                -1L
            }
            return StorageSnapshot(
                shared = shared,
                // The split comes from the Trips index pass - the same walk that produced the
                // list the owner is looking at - so the card and that list cannot disagree about
                // which folder holds what. `trips.rows` is deliberately not counted here: it
                // spans every folder the app has recorded into.
                tripFiles = counts.here,
                otherTripFiles = strays?.count ?: 0,
                // "the app's own folder" is only true of the app's own folder. After a revoked
                // grant the remainder sits in Documents instead, and only a path describes that.
                otherTripFilesInOwnFolder = strays != null &&
                    AppRoot.sameFolder(strays.path, AppRoot.privateTripsDir(context).absolutePath),
                cars = try { vm.vehicleCards().first().size } catch (e: Exception) { 0 },
                freeBytes = free,
            )
        }
    }
}

/**
 * Where the user's files are, in the words they can act on — the **STORAGE** block of the
 * page's Trips & Storage card, so it carries no card of its own.
 *
 * This block exists because the answer used to be "inside the app's private folder",
 * which a user could not see in a file manager, could not copy over USB, and could
 * not clean up by hand — and because the answer now depends on a grant no dialog can
 * request, so the page has to say which of the two it is *and* hand them the way to
 * change it. Both states are stated plainly: granted says the path, ungranted says
 * the fallback in the warning colour rather than leaving the files somewhere the
 * owner assumes is the folder named on the card.
 */
@Composable
private fun StorageSection(snapshot: StorageSnapshot, onGrant: () -> Unit) {
    val counts = StorageCopy.cardCounts(
        snapshot.tripFiles, snapshot.cars, snapshot.otherTripFiles, snapshot.otherTripFilesInOwnFolder,
    ) + (if (snapshot.freeBytes >= 0) " \u00b7 ${hudBytes(snapshot.freeBytes)} free" else "")
    Text(
        (if (snapshot.shared) AppRoot.sharedRootLabel() else "app-private folder") + " $counts",
        color = if (snapshot.shared) HudColors.TextPrimary else HudColors.Amber,
        style = HudeCfgNote(),
    )
    if (snapshot.shared) {
        // Named file by file, because this line is also what a user follows after the editor
        // tells them the garage could not be read: the folder is easy to find, the file inside
        // it is the thing they have to open.
        Spacer(Modifier.height(6.dp))
        Text(
            "${AppRoot.GARAGE_FILE} \u00b7 ${AppRoot.TRIPS}/ \u00b7 ${AppRoot.VEHICLES}/",
            color = HudColors.TextDim,
            style = HudeCfgNote(),
        )
    }
    Spacer(Modifier.height(10.dp))
    // Every Android version gets the button, because every one has a way in
    // (`AppRoot.GrantPath`); the version decides what it does. Hiding it below API 30 - as
    // this card did, on the theory that Android 10 has nothing to offer - hid the only control
    // that works there, while the sentence above it went on describing a folder the owner
    // could have had for one tap.
    val grantPath = AppRoot.grantPath(Build.VERSION.SDK_INT)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.heightIn(min = 44.dp)) {
            // Already granted is said, not offered: a button that does nothing looks
            // like a button that is broken, and the honest state is the one thing this
            // card can prove.
            HudButton(
                StorageCopy.grantButton(snapshot.shared, grantPath),
                style = HudButtonStyle.SECONDARY,
                enabled = !snapshot.shared,
                // D4: the button opens a phone screen this app cannot draw, so the cog
                // says "errand into the phone's own settings" and the label stays exact.
                glyph = HudIcons.Cog,
            ) { onGrant() }
        }
    }
    Spacer(Modifier.height(10.dp))
    Text(
        StorageCopy.storageNote(snapshot.shared, grantPath),
        color = HudColors.TextDim,
        style = HudeCfgNote(),
    )
}

/**
 * Hand the owner to the system page that grants All files access.
 *
 * There is no dialog for this: `MANAGE_EXTERNAL_STORAGE` is a special access the
 * platform only hands over from a settings screen, so the app's job ends at getting
 * them there. The per-app page is the one that lands them on this app's switch, but
 * some devices route that action nowhere; the all-files page is the same decision one
 * level up, and the app's details page is where a user can always get to. A chain of
 * three rather than one, for the same reason [openPhoneBluetoothSettings] in
 * `VehicleScreen.kt` has two: a button that throws is a button the owner never uses
 * again.
 */
private fun openStorageGrantScreen(context: Context) {
    val pkg = Uri.parse("package:" + context.packageName)
    val intents = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            add(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg))
            add(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
        add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
    }
    for (intent in intents) {
        try {
            context.startActivity(intent)
            return
        } catch (e: ActivityNotFoundException) {
            continue
        }
    }
}

/**
 * The name of one part inside an open card — the same small cyan label the page already
 * put over its storage and drive blocks, given to every part on 2026-11-30. A card holds
 * two or three decisions now and each is titled, so an owner can scan an open group for
 * the word they came for instead of reading every row in it.
 */
@Composable
private fun GroupHead(label: String) {
    Text(label, color = HudColors.Cyan, style = HudeFormLabel())
}

/**
 * One dropdown group of the App Settings page — the same `details` sheet the dashboard
 * settings page groups its rows with: [HudAccordion] with a [HudAccordionHeader] band
 * and a [HudAccordionBody]. The badge is drawn into `ic_app_*.xml` by the same script
 * that draws the schema groups' badges, `scripts/icons_to_drawables.py`, so a badge
 * here and its sibling on the unit's page cannot drift apart.
 *
 * The caller owns the open state; the page passes [SettingsLayout.tapOpen]'s rule —
 * one group open at a time, tapping the open header closes it — as `onToggle`. The
 * body is only composed while its group is open, which is why every line of feedback
 * a group prints is remembered above the groups, on the page itself.
 */
@Composable
private fun GroupCard(
    title: String,
    badge: Int,
    open: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    HudAccordion(open = open, modifier = Modifier.padding(bottom = 12.dp)) {
        HudAccordionHeader(
            title = title,
            badge = badge,
            open = open,
            onClick = onToggle,
        )
        HudAccordionBody(open = open) {
            Column(Modifier.fillMaxWidth().padding(12.dp), content = content)
        }
    }
}

/**
 * One switch, one name.
 *
 * The label and the switch used to be the two ends of a full-width row, which on this tablet
 * is 1800 px apart. Here the pair is one block inside a card: the words say what the switch
 * does, and the switch is next to them.
 *
 * The tile is as short as the finger allows. [HudToggle]'s touch target is the app's 48 dp
 * floor and that is what sets the row's height, so the padding on top of it is only what the
 * hairline needs to stay off the label - the explanatory sentence that used to sit under each
 * row is gone (2026-11-30), and with it the reason the row had to be tall.
 */
@Composable
private fun ToggleRow(
    label: String,
    on: Boolean,
    toggleLabel: String,
    onToggle: (Boolean) -> Unit,
) {
    // The pair sits on a recessed tile of the card (2026-11-30): on a page of stacked
    // cards, a bare row's label and switch read as two ends of a full-width table even
    // after the width shrank. `Track` is the palette's groove colour - the same one the
    // switch's own track wears - so the tile reads as pressed into the card, and the
    // hairline keeps its edge visible whatever the card behind it is tinted.
    Row(
        Modifier
            .fillMaxWidth()
            .clip(HudRadius.RowShape)
            .background(HudColors.Track)
            .border(1.dp, HudColors.CardHairline, HudRadius.RowShape)
            .padding(horizontal = 10.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(label, color = HudColors.Cyan, style = HudeFormLabel())
        }
        HudToggle(on = on, label = toggleLabel, onToggle = onToggle)
    }
}

/**
 * One graphics knob row: a [ToggleRow] tile showing the **effective** value — the
 * profile's, or the forced one on top of it — and, only while the knob is forced, the
 * small dim action that hands it back to the profile.
 *
 * The split is deliberate. Flipping the switch always writes an explicit value: a row
 * that shows "on" because the profile says on must not write "follow" when the owner
 * turns it off, or the app would quietly stop drawing what the switch just claimed.
 * FOLLOW PROFILE is the only way back to the store's null, and it appears only while a
 * key is set — the row never offers to undo a decision that was never forced.
 */
@Composable
private fun OverrideRow(
    label: String,
    forced: Boolean,
    on: Boolean,
    toggleLabel: String,
    onToggle: (Boolean) -> Unit,
    onFollow: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(HudRadius.RowShape)
                .background(HudColors.Track)
                .border(1.dp, HudColors.CardHairline, HudRadius.RowShape)
                .padding(horizontal = 10.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Text(label, color = HudColors.Cyan, style = HudeFormLabel())
            }
            HudToggle(on = on, label = toggleLabel, onToggle = onToggle)
        }
        if (forced) {
            Text(
                "FOLLOW PROFILE",
                color = HudColors.TextDim,
                style = HudeFormLabel(),
                modifier = Modifier
                    .padding(top = 2.dp, start = 10.dp)
                    .clickable(onClick = onFollow),
            )
        }
    }
}

/**
 * One thing the always-on lane needs from the phone, whether the phone has granted it, and the
 * button that goes to the page where the answer changes.
 *
 * `ok = null` means the question cannot be read at all (MIUI's autostart switch), which is a
 * different state from "no" and is deliberately not drawn as one: a warning line about a
 * permission the app cannot inspect is a lie either way, so the row says what to do instead of
 * giving a verdict.
 */
@Composable
private fun GrantRow(
    label: String,
    ok: Boolean?,
    okLine: String,
    needLine: String,
    buttonLabel: String,
    onTap: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // The answer, drawn. A typed U+25CF is a mark this app can neither size nor weight and
            // the bench phone's font has already failed on a relative of it (see HudSelectMenu's
            // row mark), so the pair is the app's own: a check for granted, the warn triangle for
            // not. `ok = null` deliberately wears nothing rather than a third dot — a verdict about
            // a switch no API can read is a lie either way — but it keeps the column's width.
            when (ok) {
                true -> Image(
                    HudIcons.Check,
                    contentDescription = "granted",
                    colorFilter = ColorFilter.tint(HudColors.Green),
                    modifier = Modifier.size(HudGlyphSize.Row.dp),
                )
                false -> Image(
                    HudIcons.Warn,
                    contentDescription = "not granted",
                    colorFilter = ColorFilter.tint(HudColors.Amber),
                    modifier = Modifier.size(HudGlyphSize.Row.dp),
                )
                null -> Spacer(Modifier.size(HudGlyphSize.Row.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(label, color = HudColors.Cyan, style = HudeFormLabel())
        }
        Spacer(Modifier.height(2.dp))
        Text(if (ok == true) okLine else needLine, color = HudColors.TextMuted, style = HudeCfgNote())
        Spacer(Modifier.height(6.dp))
        HudButton(
            buttonLabel,
            modifier = Modifier.fillMaxWidth(),
            style = HudButtonStyle.SECONDARY,
            // `action.system-panel`: every one of these buttons leaves the app for a page the
            // phone owns about this app. Cog is the ledger's mark for that, and the word on the
            // button says which page.
            glyph = HudIcons.Cog,
        ) { onTap() }
    }
}

/**
 * What a city search left for the card to do with: the sentence to print under the field,
 * and the rows to offer when the answer is not one place.
 */
internal data class CitySearch(val line: String, val choices: List<Place>)

/**
 * Search the owner's typed city, and store whatever the search settles.
 *
 * The lookup runs here, at save time, and never once per feed: a typed city is one line
 * of text the owner changes once a year, while the schedule asks about it on every pass.
 *
 * It no longer stores the gazetteer's first answer. One answer is stored at once; several
 * come back as [CitySearch.choices] for the owner to choose between, and **nothing is
 * stored in that case** — a working fallback must not be wiped because a search was
 * ambiguous. Zero answers keeps the text with no position behind it, which is what lets the
 * field show what was typed while PUSH NOW knows there is nothing to fetch for it.
 */
internal suspend fun searchWeatherCity(
    typed: String?,
    feed: WeatherCoordinator,
    settings: WeatherWriter,
): CitySearch {
    val query = typed?.trim().orEmpty()
    if (query.isEmpty()) {
        settings.setCity(null, null)
        return CitySearch("Fallback city cleared.", emptyList())
    }
    val found = feed.searchCity(query)
    return when (found.size) {
        0 -> {
            settings.setCity(query, null)
            CitySearch("\"$query\" not found.", emptyList())
        }
        1 -> {
            val place = found[0]
            settings.setCity(query, place)
            CitySearch("Fallback: ${placeLabel(place)}", emptyList())
        }
        else -> CitySearch(
            "\"$query\" is ${found.size} places \u2014 tap the one you mean.",
            found,
        )
    }
}

/**
 * Change the language place names come back in, and bring the saved city with it.
 *
 * The saved city is re-read by its gazetteer id, so the card and the panel both move to the
 * new language instead of the card reading `Monachium` while the unit is being fed
 * `Monaco di Baviera` — the owner does not have to re-type and re-pick a town they already
 * saved just to change the spelling of its name. A row saved before ids were stored cannot
 * be re-named, and the returned line says so rather than failing silently.
 */
internal suspend fun applyPlaceLanguage(
    tag: String,
    feed: WeatherCoordinator,
    settings: WeatherWriter,
    current: CityFallback,
): String {
    val chosen = PlaceLanguages.byTag(tag)?.tag ?: return "That language is not offered."
    settings.setLanguage(chosen)
    val saved = current.place
        ?: return "Place names will be in ${PlaceLanguages.endonymOf(chosen)}."
    if (saved.id == null) {
        return "Place names will be in ${PlaceLanguages.endonymOf(chosen)} \u2014 " +
            "save ${saved.name} once more to re-name it."
    }
    val renamed = feed.renamePlace(saved, chosen)
        ?: return "Place names will be in ${PlaceLanguages.endonymOf(chosen)} \u2014 " +
            "${saved.name} could not be re-read, so it stays as it is."
    settings.setCity(current.typed, renamed)
    // Both providers hand back the *native* name when they have no translation for a place,
    // so a single odd row can still arrive in a script the panel has no glyphs for. Saying
    // it now, at the moment the owner is looking at the card, beats them finding the
    // coordinates on the dash and hunting for the reason.
    val onPanel = PlaceNames.panelLabel(renamed.name) != null
    return "Fallback: ${placeLabel(renamed)}" +
        if (onPanel) "" else " \u00b7 the unit shows its coordinates for that name"
}

/** "Munich, Bavaria, Germany" — which of the several Münchs this app picked, in full. */
internal fun placeLabel(place: Place): String =
    listOfNotNull(place.name, place.admin1, place.country).joinToString(", ")

/**
 * One candidate row, and the part that tells it apart from its neighbour.
 *
 * The number is not decoration: a search for `Roma` answers with two rows that both read
 * "Roma, Veneto, Italy" — one of 33 people, one of 13 — so without the count the owner is
 * asked to choose between identical labels. A row that is not a settlement at all (the
 * kind that only appears when a name has no settlement in the gazetteer) says so instead.
 */
internal fun placeChoiceLabel(place: Place): String {
    val people = place.population
    val hint = when {
        people != null -> String.format(Locale.US, "%,d people", people)
        !place.isSettlement -> "not a town"
        else -> null
    }
    return listOfNotNull(placeLabel(place), hint).joinToString(" \u00b7 ")
}

/**
 * The feed in one line: when it last reached the unit, which position it used, and what
 * it called that place. A blank is worse than the truth, because the dashboard next to
 * this screen is showing weather the phone sent and the owner cannot tell how old it is.
 */
internal fun weatherStatusLine(status: WeatherStatus, nowMs: Long = System.currentTimeMillis()): String {
    if (status.busy) return "asking the weather service now..."
    val pushed = status.lastPushAt
    if (pushed == null || pushed == WeatherSettings.NO_EPOCH) return "not fed yet"
    val ageMin = ((nowMs - pushed).coerceAtLeast(0L)) / 60_000L
    val source = when (status.source) {
        PositionSource.FIX -> "unit GNSS"
        PositionSource.CACHE -> "last known position"
        PositionSource.CITY -> "typed city"
        null -> "unknown position"
    }
    return "fed ${status.label?.takeIf { it.isNotBlank() } ?: "no name"} | $source | ${ageMin} min ago"
}
