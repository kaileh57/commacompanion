package app.comma.drives

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import app.comma.R
import app.comma.ui.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private const val DAY = 86_400_000L
private enum class Edge { Start, End }

@Composable
internal fun FilterSheet(filter: DateFilter, today: Long, close: () -> Unit, save: (DateFilter) -> Unit) {
    var from by rememberSaveable { mutableStateOf(filter.from) }
    var to by rememberSaveable { mutableStateOf(filter.to) }
    var preserved by rememberSaveable { mutableStateOf(filter.preserved) }
    var editing by rememberSaveable { mutableStateOf<Edge?>(null) }
    var apply by rememberSaveable { mutableStateOf(false) }
    val first = today - 364
    DriveSheet({ if (apply) save(DateFilter(from, to, preserved)) else close() }) { dismiss ->
        SheetTitle("Filter")
        DateRow("Start date", from, { editing = Edge.Start }) { from = null }
        DateRow("End date", to, { editing = Edge.End }) { to = null }
        DriveSwitch("Preserved only", preserved) { preserved = it }
        Spacer(Modifier.height(Space.xl))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            DriveAction("Cancel", Modifier.weight(1f), click = dismiss)
            DriveAction("Save", Modifier.weight(1f), primary = true) {
                apply = true
                dismiss()
            }
        }
        when (editing) {
            Edge.Start -> DayDialog(from, first, to ?: today, { editing = null }) { from = it }
            Edge.End -> DayDialog(to, from ?: first, today, { editing = null }) { to = it }
            null -> Unit
        }
    }
}

@Composable
private fun DateRow(name: String, day: Long?, edit: () -> Unit, clear: () -> Unit) {
    val value = day?.let { LocalDate.ofEpochDay(it).format(DateTimeFormatter.ofPattern("MMM d, yyyy")) }
    Item(null, name, end = {
        Label(value ?: "Any", Type.label, if (value != null) colors.text else colors.muted)
        if (value == null) Glyph(R.drawable.ic_chevron_right, colors.muted, Space.lg)
        else DriveIcon(R.drawable.ic_x, "Clear $name", click = clear)
    }, onClick = edit)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayDialog(day: Long?, min: Long, max: Long, close: () -> Unit, choose: (Long) -> Unit) {
    val selectable = remember(min, max) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis / DAY in min..max
        }
    }
    val state = rememberDatePickerState(initialSelectedDateMillis = (day ?: max).coerceIn(min, max) * DAY,
        yearRange = LocalDate.ofEpochDay(min).year..LocalDate.ofEpochDay(max).year, selectableDates = selectable)
    val palette = DatePickerDefaults.colors(containerColor = colors.raised,
        selectedDayContainerColor = colors.text, selectedDayContentColor = colors.raised,
        dayContentColor = colors.text, todayContentColor = colors.text, todayDateBorderColor = colors.text)
    DatePickerDialog(onDismissRequest = close, colors = palette, confirmButton = {
        TextButton(onClick = {
            state.selectedDateMillis?.let { choose(it / DAY) }
            close()
        }) { Label("Done", Type.action, colors.text) }
    }, dismissButton = { TextButton(onClick = close) { Label("Cancel", Type.label) } }) {
        DatePicker(state, colors = palette, title = null, headline = null, showModeToggle = false)
    }
}
