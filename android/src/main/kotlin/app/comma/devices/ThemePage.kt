package app.comma.devices

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import app.comma.CompanionApp
import app.comma.R
import app.comma.core.*
import app.comma.ui.*

@Composable
fun ThemePage(state: CompanionState, app: CompanionApp, nav: Router) {
    ScrollPage {
        Theme.entries.forEach { theme ->
            val sample = palettes[theme]
            val selected = state.theme == theme
            Row(Modifier.fillMaxWidth().heightIn(min = Space.button).clickable {
                app.edit { it.copy(theme = theme) }
            }, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.lg)) {
                if (sample != null) {
                    Box(Modifier.size(Space.xl).background(sample.bg, CircleShape)
                        .border(androidx.compose.ui.unit.Dp.Hairline, colors.muted, CircleShape)
                        .padding(Space.sm).background(sample.active, CircleShape))
                } else Box(Modifier.size(Space.xl), androidx.compose.ui.Alignment.Center) {
                    Glyph(R.drawable.ic_sun_moon)
                }
                Label(theme.label, modifier = Modifier.weight(1f))
                CheckMark(selected)
            }
            Rule()
        }
        Section("Preferences")
        Toggle(R.drawable.ic_volume_2, "Voice guidance", state.voice) { app.edit { it.copy(voice = !it.voice) } }
        Rule()
        Toggle(R.drawable.ic_gauge, "Metric units", state.metric, if (state.metric) "km · km/h" else "mi · mph") {
            app.edit { it.copy(metric = !it.metric) }
        }
        Rule()
        Toggle(R.drawable.ic_vibrate, "Haptics", state.haptics) { app.edit { it.copy(haptics = !it.haptics) } }
        Rule()
        Toggle(R.drawable.ic_activity, "Reduce motion", state.reducedMotion) {
            app.edit { it.copy(reducedMotion = !it.reducedMotion) }
        }
        Rule()
        // The mock has no car to set the pace, so a demo drive can run ahead of the clock.
        Item(R.drawable.ic_fast_forward, "Demo speed", end = {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                PACES.forEach { pace ->
                    val chosen = state.pace == pace
                    Box(Modifier.size(Space.hit).press { app.edit { it.copy(pace = pace) } }
                        .background(if (chosen) colors.active.copy(.12f) else colors.raised, CircleShape),
                        androidx.compose.ui.Alignment.Center) {
                        Label("$pace×", Type.label, if (chosen) colors.ink else colors.text)
                    }
                }
            }
        })
        Section("About")
        Item(R.drawable.ic_info, "comma", "0.1.0 · Offline demo")
        Rule()
        LicensesRow { nav.open(Panel.Licenses) }
    }
}
