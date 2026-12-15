package app.comma.drives

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.comma.R
import app.comma.core.*
import app.comma.ui.*
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DrivesPage(state: CompanionState, nav: Router) = key(state.selected) {
    var from by rememberSaveable { mutableStateOf<Long?>(null) }
    var to by rememberSaveable { mutableStateOf<Long?>(null) }
    var preserved by rememberSaveable { mutableStateOf(false) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberLazyListState()
    val today = LocalDate.now().toEpochDay()
    val filter = DateFilter(from, to, preserved)
    val totals = remember(state.selected, state.drives, state.metric) { state.totals.label(state.metric) }
    val results by produceState<List<Drive>?>(null, state.drives, filter, today) {
        value = withContext(Dispatchers.Default) {
            filter.apply(state.history, today).sortedByDescending(Drive::timestamp)
        }
    }
    val drives = results
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth / LocalDensity.current.fontScale
        val narrow = width < 360.dp
        val margin = Space.gutter
        Column {
            Row(Modifier.fillMaxWidth().padding(start = margin, end = margin - Space.md),
                verticalAlignment = Alignment.CenterVertically) {
                Text(totals, style = Type.label, color = colors.muted, modifier = Modifier.weight(1f))
                DriveIcon(R.drawable.ic_list_filter, "Filter", filter.active) {
                    filtering = true
                }
            }
            if (drives.isNullOrEmpty()) {
                Box(Modifier.fillMaxWidth().padding(vertical = Space.row), Alignment.Center) {
                    Label(if (drives == null) "Loading" else "No drives in this range", Type.body, colors.muted)
                }
            }
            else LazyColumn(Modifier.fillMaxWidth(), state = scroll, contentPadding = PaddingValues(bottom = Space.xl)) {
                items(drives, key = Drive::id) { drive ->
                    Column(Modifier.fillMaxWidth().driveClick {
                        nav.route = drive.id
                        nav.page = Page.Review
                    }.padding(horizontal = margin)) {
                        DriveRow(drive, state.metric, narrow, !narrow && width < 400.dp)
                    }
                }
            }
        }
    }
    if (filtering) FilterSheet(filter, today, { filtering = false }) { dates ->
        if (dates != filter) scroll.requestScrollToItem(0)
        from = dates.from
        to = dates.to
        preserved = dates.preserved
        filtering = false
    }
}

@Composable
private fun DriveRow(drive: Drive, metric: Boolean, narrow: Boolean, compact: Boolean) {
    val facts = remember(drive, metric) {
        listOf(date(drive.timestamp, "EEE, MMM d"), drive.hours, duration(drive.durationSec), distance(drive.meters, metric))
    }
    Column(Modifier.fillMaxWidth().heightIn(min = Space.row * 2).padding(vertical = Space.lg),
        verticalArrangement = Arrangement.Center) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            DriveCell(facts[0], facts[1], Modifier.weight(if (narrow) 1f else 1.71f))
            DriveCell(facts[2], facts[3], Modifier.weight(if (narrow) 1f else .76f))
            if (!narrow) Endpoints(drive, compact)
        }
        if (narrow) {
            Spacer(Modifier.height(Space.sm))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Endpoints(drive, compact)
            }
        }
        Spacer(Modifier.height(Space.md))
        EventStrip(drive)
    }
}

@Composable
private fun RowScope.Endpoints(drive: Drive, compact: Boolean) {
    DriveCell(drive.origin, null, Modifier.weight(1f), compact)
    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
        DriveCell(drive.title, null, Modifier.weight(1f), compact)
        if (drive.preserve) Glyph(R.drawable.ic_bookmark, colors.muted, Space.lg, "Preserved")
    }
}

@Composable
private fun DriveCell(title: String, detail: String?, modifier: Modifier, compact: Boolean = false) {
    Column(modifier) {
        Text(title, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = (if (compact) Type.small else Type.label).copy(fontWeight = FontWeight.SemiBold, lineBreak = LineBreak.Heading))
        if (detail != null) Text(detail, style = Type.small.copy(fontWeight = FontWeight.Normal, lineBreak = LineBreak.Heading),
            color = colors.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
