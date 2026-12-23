package com.alefinot.dashboardpp.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.alefinot.dashboardpp.R
import com.alefinot.dashboardpp.ui.theme.HudBrushes
import com.alefinot.dashboardpp.ui.theme.HudColors
import com.alefinot.dashboardpp.ui.theme.HudeSplash

/**
 * The startup screen: the one face of the app shown before the shell.
 *
 * It is not a page and carries no state of its own. [MainActivity] holds it up
 * while the preferences warm (the one idle stretch a cold start gets) and for a
 * minimum beat, then fades it away and composes [DashboardRoot] underneath it.
 * Nothing on it is actionable: no tap skips it, because the work it waits on is
 * the work the first frame needs, and a tap that outruns it would only hand the
 * owner a first frame drawn on the shipped defaults.
 *
 * The furniture is the app's own: the gauge from the launcher's family
 * (`ic_splash`, the same dial scaled up for a maskless surface) and the
 * wordmark in [HudeSplash] filled with the `h2` gradient, over a loading bar.
 * Nothing else: no subtitle, no version line — the screen is the logo, the
 * title, and the bar.
 */
@Composable
fun StartupScreen() {
    Box(
        Modifier
            .fillMaxSize()
            .background(HudColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(R.drawable.ic_splash),
                contentDescription = null,
                modifier = Modifier.size(128.dp),
            )
            Spacer(Modifier.height(20.dp))
            Text(
                "Dashboard ++",
                style = HudeSplash.copy(brush = HudBrushes.title),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            LinearProgressIndicator(
                color = HudColors.Cyan,
                modifier = Modifier.width(160.dp),
            )
        }
    }
}
