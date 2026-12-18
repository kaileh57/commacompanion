package app.comma.navigation

import androidx.compose.foundation.background
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.toSize
import app.comma.R
import app.comma.core.*
import app.comma.ui.*

private const val ROWS = 4

internal val Source.icon get() = when (this) {
    Source.Recent -> R.drawable.ic_clock_3
    Source.Favorite -> R.drawable.ic_star
    Source.Nearby -> R.drawable.ic_map_pin
    Source.Custom -> R.drawable.ic_search
}

@Composable
internal fun DestinationPicker(state: CompanionState, picker: DrivePicker, plan: RoutePlan,
                               modifier: Modifier, dismiss: () -> Unit) {
    val setup = picker.setup
    val suggestions = placeSearch(state, setup.query, picker.session, ROWS, paused = setup.choice != null)
    PickerContent(state, picker, plan, suggestions, modifier, dismiss)
}

@Composable
internal fun PickerContent(state: CompanionState, picker: DrivePicker, plan: RoutePlan, suggestions: List<Suggestion>,
                           modifier: Modifier, dismiss: () -> Unit) {
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val reduced = LocalReduced.current
    val setup = picker.setup
    fun select(place: Place) {
        picker.setup = setup.choose(place)
        focus.clearFocus()
    }
    val distance = with(LocalDensity.current) { Space.button.toPx() }
    val close by rememberUpdatedState(dismiss)
    val atTop = remember(distance) {
        object : NestedScrollConnection {
            private var drag = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                drag = (drag + available.y).coerceAtLeast(0f)
                if (drag > distance) close()
                return Offset(0f, available.y.coerceAtLeast(0f))
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                drag = 0f
                return Velocity.Zero
            }
        }
    }
    BoxWithConstraints(modifier.fillMaxSize().nestedScroll(atTop)) {
        val gap = if (maxHeight < Space.row * 6) Space.sm else Space.lg
        // With no suggestions or chosen place, leave all available space to the map. A place being routed keeps the
        // full row, so the routing or waiting line clears the gesture bar.
        val summary by animateDpAsState(if (plan.idle && !picker.searching) Space.lg else Space.hit,
            if (reduced) snap() else tween(150), label = "Preview details")
        val available = maxHeight - Space.button - gap * 2 - Space.hit
        val capacity = ((available - Space.row * 2) / Space.row).toInt().coerceIn(1, 4)
        val count = if (setup.choice == null) minOf(suggestions.size, capacity) else 0
        val rows by animateDpAsState(Space.row * count, if (reduced) snap() else spring(.9f, 380f),
            label = "Route space")
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                SearchAddress(setup, Modifier.weight(1f), { picker.setup = setup.type(it) }) {
                    suggestions.firstOrNull()?.let { select(it.place) }
                }
                RoundButton(R.drawable.ic_chevron_down, "Close picker", filled = false, onClick = dismiss)
            }
            Spacer(Modifier.height(gap))
            val list = rememberLazyListState()
            LaunchedEffect(setup.query) { list.scrollToItem(0) }
            if (rows > androidx.compose.ui.unit.Dp.Hairline) LazyColumn(Modifier.fillMaxWidth().height(rows).clipToBounds(), state = list) {
                items(suggestions, key = { s -> s.place.key }) { s ->
                    val place = s.place
                    val selected = plan.place == place
                    val tint by animateColorAsState(if (selected) colors.ink else colors.muted, label = "Preview")
                    Row(Modifier.fillMaxWidth().height(Space.row)
                        .then(if (reduced) Modifier else Modifier.animateItem())
                        .clip(RoundedCornerShape(Space.md)).clickable { select(place) }
                        .semantics { this.selected = selected }
                        .padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.lg)) {
                        Glyph(s.source.icon, tint, Space.gutter - Space.xs)
                        Column(Modifier.weight(1f)) {
                            Label(place.name)
                            Label(place.detail, Type.detail, colors.muted)
                        }
                        Glyph(if (selected) R.drawable.ic_route else R.drawable.ic_arrow_up_left, tint,
                            Space.gutter - Space.xs)
                    }
                }
            }
            Spacer(Modifier.height(minOf(rows, gap)))
            // A measured aperture. One live MapView is kept behind both this slot and the flight.
            Box(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned {
                if (picker.open && !state.driving && it.size.height > 0) {
                    picker.bounds = Rect(it.positionInRoot(), it.size.toSize())
                }
            }.semantics { contentDescription = if (plan.idle) "Map" else "Preview route to ${plan.place.name}" }) {
                // A route for the comma comes from OpenStreetMap data, credited where it is drawn.
                if (state.current.ble && !plan.idle) Label(Osm.ATTRIBUTION,
                    Modifier.align(Alignment.BottomEnd).padding(Space.sm)
                        .background(colors.bg, RoundedCornerShape(Space.xs)).padding(horizontal = Space.xs),
                    Type.small, colors.muted)
            }
            Box(Modifier.height(summary), contentAlignment = Alignment.Center) {
                val details = when {
                    picker.searching -> if (state.current.ble && carOrigin() == null) Whereabouts.waiting(context) else "Routing"
                    plan.idle -> if (state.current.ble) Osm.failure ?: Osm.ATTRIBUTION else ""
                    else -> {
                        val minutes = (plan.durationMs + 59_999) / 60_000
                        val arrival = date(plan.arrival(nowMillis(15_000)), "h:mm a")
                        "${distance(plan.meters, state.metric)}  ·  ${duration(minutes.toInt() * 60)}  ·  $arrival"
                    }
                }
                Crossfade(details, animationSpec = if (plan.idle || picker.searching || reduced) snap() else tween(150),
                    label = "Arrival") {
                    Label(it, Type.label, colors.muted)
                }
            }
        }
    }
}

@Composable
private fun SearchAddress(setup: DriveSetup, modifier: Modifier, type: (String) -> Unit, pick: () -> Unit) {
    val shape = RoundedCornerShape(Space.lg)
    TextField(setup.query, type, modifier.clip(shape), singleLine = true,
        textStyle = Type.body, placeholder = { Label("Where to?", Type.body, colors.muted) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, capitalization = KeyboardCapitalization.Words),
        keyboardActions = KeyboardActions(onSearch = { pick() }),
        leadingIcon = {
            Glyph(if (setup.choice != null) R.drawable.ic_map_pin else R.drawable.ic_search,
                if (setup.choice != null) colors.ink else colors.muted, Space.gutter - Space.xs)
        },
        trailingIcon = if (setup.query.isEmpty()) null else {
            { RoundButton(R.drawable.ic_x, "Clear address", filled = false) { type("") } }
        },
        colors = TextFieldDefaults.colors(
            unfocusedContainerColor = colors.raised, focusedContainerColor = colors.raised,
            unfocusedTextColor = colors.text, focusedTextColor = colors.text,
            focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
            unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent))
}
