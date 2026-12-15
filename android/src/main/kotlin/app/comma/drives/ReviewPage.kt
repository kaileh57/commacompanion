package app.comma.drives

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.comma.CompanionApp
import app.comma.R
import app.comma.core.*
import app.comma.ui.*

private enum class ReviewPanel { Files, More }

@Composable
fun ReviewPage(state: CompanionState, app: CompanionApp, nav: Router) {
    val drive = state.history.firstOrNull { it.id == nav.route } ?: return
    key(drive.id) {
        val replay = rememberSaveable(saver = Replay.saver(drive)) { Replay(drive.durationMs, drive.positionMs) }
        var panel by rememberSaveable { mutableStateOf<ReviewPanel?>(null) }
        val saved by rememberUpdatedState(drive.positionMs)
        fun save() {
            val position = replay.time
            if (position != saved) app.edit { it.updateDrive(drive.id) { d -> d.copy(positionMs = position) } }
        }
        LifecycleResumeEffect(replay) {
            onPauseOrDispose {
                replay.pause()
                save()
            }
        }
        LaunchedEffect(replay, replay.playing, replay.map) {
            if (replay.playing) replay.advance() else save()
        }
        BackHandler(replay.zoomed && nav.page == Page.Review) { replay.clearZoom() }
        DriveHeader(drive.header) {
            if (replay.zoomed) replay.clearZoom() else nav.back()
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = Space.gutter, vertical = Space.xl)) {
            TimelineView(drive, replay)
            Spacer(Modifier.height(Space.xl))
            ReviewTools(replay) {
                replay.pause()
                panel = it
            }
            Spacer(Modifier.height(Space.md))
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(Space.lg))
                .background(colors.raised)) {
                if (replay.map) ReviewMap(drive, replay) else VideoPane(replay)
            }
            Spacer(Modifier.height(Space.xl))
            PlaybackControls(replay)
            PlayheadStatus(drive, state.metric, replay) { stamp, add ->
                app.edit { it.updateDrive(drive.id) { d ->
                    d.copy(bookmarks = if (add) d.bookmarks + stamp else d.bookmarks - stamp)
                } }
            }
        }
        when (panel) {
            ReviewPanel.More -> MoreSheet(drive, state, app) { panel = null }
            ReviewPanel.Files -> FilesSheet(drive, replay, state.current, app) { panel = null }
            null -> Unit
        }
    }
}

@Composable
private fun ReviewTools(replay: Replay, show: (ReviewPanel) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Tab("Video", !replay.map) { replay.map = false }
        Spacer(Modifier.width(Space.lg))
        Tab("Map", replay.map) { replay.map = true }
        Spacer(Modifier.weight(1f))
        Box(Modifier.sizeIn(minHeight = Space.hit, minWidth = Space.hit).driveClick { show(ReviewPanel.Files) },
            Alignment.Center) { Label("Files", Type.label) }
        DriveIcon(R.drawable.ic_ellipsis, "More") { show(ReviewPanel.More) }
    }
}

@Composable
private fun Tab(text: String, active: Boolean, select: () -> Unit) {
    Box(Modifier.sizeIn(minHeight = Space.hit, minWidth = Space.hit).driveClick(click = select)
        .semantics { role = Role.Tab; selected = active }, Alignment.CenterStart) {
        Label(text, Type.action, if (active) colors.text else colors.muted)
    }
}
