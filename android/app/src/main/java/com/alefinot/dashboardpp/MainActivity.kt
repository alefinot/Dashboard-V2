package com.alefinot.dashboardpp

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.alefinot.dashboardpp.service.TripLogService
import com.alefinot.dashboardpp.storage.AppRoot
import com.alefinot.dashboardpp.trips.RecorderSettings
import com.alefinot.dashboardpp.trips.TripRuntime
import com.alefinot.dashboardpp.ui.components.ClearFocusOnTapOutside
import com.alefinot.dashboardpp.ui.components.ClearFocusWhenKeyboardCloses
import com.alefinot.dashboardpp.ui.map.MapStylePref
import com.alefinot.dashboardpp.ui.map.OsmdroidSetup
import com.alefinot.dashboardpp.ui.screens.DashboardRoot
import com.alefinot.dashboardpp.ui.screens.StartupScreen
import com.alefinot.dashboardpp.ui.theme.GraphicsProfiles
import com.alefinot.dashboardpp.ui.theme.GraphicsRuntime
import com.alefinot.dashboardpp.ui.theme.HudMotion
import com.alefinot.dashboardpp.ui.theme.HudTheme
import com.alefinot.dashboardpp.viewmodel.ConnectionViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    /**
     * The startup gate. [warmPreferences] sets it when the preferences have
     * landed; the startup screen stays up until then (and for a minimum beat
     * either way), so the first frame of the shell is drawn on the owner's
     * choices rather than on the shipped defaults. A plain Compose state
     * object, written on the main dispatcher by [warmPreferences], read by
     * the `setContent` gate below.
     */
    private val preferencesWarmed = mutableStateOf(false)

    companion object {
        /** The startup screen's floor: a warm that finishes instantly still reads as a splash. */
        private const val STARTUP_MIN_VISIBLE_MS = 900L

        /**
         * The ceiling on waiting for the warm. The warm is meant to be quick, but
         * a stall in it must not trap the owner on the startup screen: past this
         * the shell composes on the defaults, exactly as it did before the gate.
         */
        private const val STARTUP_MAX_WAIT_MS = 4_000L

        private const val STARTUP_POLL_MS = 50L
    }

    /**
     * The dialer, from the Application (2026-11-26, background link plan §2).
     *
     * It used to be built here and disposed with the window, which is what made a link a
     * thing this phone only had while a page was open: the ladder, the re-arm timer and the
     * weather tick were fields of it. Same class, one level up, so the page in front of the
     * driver and the always-on lane cannot each be reaching for a different car.
     */
    val vm: ConnectionViewModel by lazy { (application as DashboardApp).controller }

    /**
     * POST_NOTIFICATIONS is asked for on Android 13+ because the foreground
     * service that keeps the trip log alive shows an ongoing notification. A
     * foreground service whose notification is blocked gets torn down on many
     * devices, which would silently punch holes into the recording. The grant is
     * not required to record — only to show why recording is running — so the
     * app behaves the same when the user refuses.
     *
     * WRITE_EXTERNAL_STORAGE rides along on Android 8.1 through 10, where it is what makes
     * `Documents/Dashboard++` writable at all: on 8.1/9 because scoped storage does not exist,
     * on Android 10 because this app opts out of it with `requestLegacyExternalStorage` (see
     * [AppRoot.isGranted] for the measurements, and for why the ask stops at API 29). Refusing it
     * changes nothing about whether a drive is recorded: the files land in the app-private folder
     * and the Storage card says so, which is the same degraded path a 11+ device without All
     * files access takes. From Android 11 that page, not this dialog, is where an owner goes -
     * `MANAGE_EXTERNAL_STORAGE` is a special access and no code can bring the dialog up for it.
     *
     * The result is not looked at: the recorder runs either way, and because [AppRoot] re-decides
     * which folder to write into on every lookup, an Allow that arrives after launch takes effect
     * on the next write rather than at the next install.
     */
    private val permissionRequests = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPermissionsIfNeeded()
        warmPreferences()
        val versionName = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull()
        setContent {
            HudTheme {
                // The startup screen: up until the preferences have warmed and a
                // minimum beat has passed, then faded away over the shell, which
                // composes only once the gate lifts. The shell's first frame is
                // therefore drawn on the owner's choices, not on the defaults the
                // warm races against when the shell composes straight away.
                var showStartup by remember { mutableStateOf(true) }
                LaunchedEffect(Unit) {
                    delay(STARTUP_MIN_VISIBLE_MS)
                    val deadline = System.currentTimeMillis() + STARTUP_MAX_WAIT_MS
                    while (!preferencesWarmed.value && System.currentTimeMillis() < deadline) {
                        delay(STARTUP_POLL_MS)
                    }
                    showStartup = false
                }
                if (!showStartup) {
                    // One rule for every text field in the app, both halves of it
                    // at the window: Back closes the keyboard and the field lets
                    // go of focus at the same moment, and a tap anywhere outside
                    // the field being typed into closes the keyboard the same way.
                    ClearFocusWhenKeyboardCloses()
                    ClearFocusOnTapOutside {
                        DashboardRoot(this, vm)
                    }
                }
                AnimatedVisibility(
                    visible = showStartup,
                    enter = fadeIn(tween(if (HudMotion.enabled) HudMotion.ENTRANCE_MS else 0)),
                    exit = fadeOut(tween(if (HudMotion.enabled) HudMotion.ENTRANCE_MS else 0)),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    StartupScreen(versionName)
                }
            }
        }
    }

    /**
     * The display lane (2.0.7/179, widened 2026-11-19).
     *
     * The app comes to the front and asks the recording service for a reader of the unit's
     * stream: no file, no wake lock, no notification. That is what keeps a finished drive's
     * map moving, and it is also what makes the Live page live before anybody presses START -
     * the map, the HUD and the five-minute traces all follow the unit while the app is open.
     * Nothing is asked for without a link: [TripLogService.watch] is a no-op when there is no
     * device key, and [onStop] puts the lane down again, because "while the app is open" is the
     * promise that keeps this from costing battery the rest of the day.
     */
    override fun onStart() {
        super.onStart()
        TripLogService.setAppForeground(true)
        // The always-on lane is asked for on the way in (plan §4): a phone that rebooted
        // while the app was force-stopped - the one case a boot receiver cannot answer - gets
        // its companion back the first time the owner opens the app, not at the next reboot.
        // The switch is read first because asking costs an announcement: the lane puts its
        // notification up before it can re-derive that the owner turned it off, and a
        // notification that appears and vanishes on every launch is worse than no ask.
        lifecycleScope.launch {
            if (RecorderSettings(this@MainActivity).backgroundEnabled.first()) {
                TripLogService.ensure(this@MainActivity)
            }
        }
        val state = TripRuntime.state.value
        if (!state.recording && !state.paused && !state.polling) {
            TripLogService.watch(this)
        }
    }

    /**
     * Away from the app, the display-only reader goes; a drive that is open or paused keeps
     * its service, because that one is writing the file and needs the silence baseline the
     * 120 s seal is measured against. A rotation is not a visit to the background, so it does
     * not tear the lane down and rebuild it for nothing.
     */
    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        TripLogService.setAppForeground(false)
        if (TripRuntime.state.value.watching) TripLogService.stop(this, keepDisplay = false)
    }

    /**
     * The app's switches live in DataStore, which never answers synchronously, and
     * the splash window is the only stretch of idle the app gets before its first
     * frame is on screen. Reading them there - off the main thread, mirrored onto
     * the theme on it - is what lets the first page entrance know the motion switch
     * as it composes, rather than starting to animate and stopping mid-fade. The
     * recording switch matters the same way to the service start in [ConnectedTabs],
     * whose cold path is a DataStore read on the boot critical path otherwise.
     */
    private fun warmPreferences() {
        lifecycleScope.launch(Dispatchers.Main) {
            val settings = RecorderSettings(application)
            withContext(Dispatchers.IO) { settings.warm() }
            HudMotion.setPrefEnabled(settings.motionEnabled.first())
            // The map ground, for the same reason and by the same mechanism: a map that
            // asked DataStore itself would draw its first frame on the shipped default and
            // swap the basemap a beat later. Mirrored here, the first map a cold start shows
            // is already the ground the owner chose.
            MapStylePref.set(settings.mapStyle.first())
            // The graphics inputs, for the same reason and by the same mechanism: the
            // first frame composes on the owner's tier — and the tile memory count osmdroid
            // will read at its next provider — instead of on the shipped defaults. One
            // read for the five rows, so no frame can land between them.
            val gfx = settings.graphicsInputs()
            GraphicsRuntime.setInputs(
                gfx.profile,
                GraphicsProfiles.Overrides(gfx.shadows, gfx.glides, gfx.charts, gfx.chrome),
            )
            OsmdroidSetup.applyMemoryTiles(GraphicsRuntime.quality.memoryTiles)
            // The startup gate lifts here: everything the first frame reads has
            // landed, so the shell composes on the owner's choices.
            preferencesWarmed.value = true
        }
    }

    /**
     * The radio permissions are *not* asked for here. They are asked for by the shell
     * ([ConnectedTabs]) the moment it composes, which is the first moment there is a page
     * on screen to explain a refusal - and the same launcher is what a grant resumes
     * through, so the ask and the retry are one piece. Android 13 notifications, by
     * contrast, have nothing to do with reaching the dashboard, so they keep their own
     * quiet ask at launch.
     */
    private fun requestPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) permissionRequests.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // The two asks never overlap an API level: notifications are 33+ and this one is Android
        // 8.1 through 10 only, so the single launcher is never asked to hold two permissions at
        // once. From Android 11 neither fires and nothing is shown at launch - All files access
        // has no dialog to raise, and the Storage card is how an owner gets to its page.
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q && !AppRoot.isGranted(this)) {
            permissionRequests.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }
}
