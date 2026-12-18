package app.comma.ui

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.input.*
import app.comma.CompanionApp
import app.comma.R
import app.comma.core.*
import app.comma.devices.*
import app.comma.drives.*
import app.comma.navigation.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Panels(app: CompanionApp, state: CompanionState, nav: Router, start: (Place) -> Unit) {
    val reduced = LocalReduced.current
    val holder = rememberSaveableStateHolder()
    AnimatedContent(nav.page, transitionSpec = {
        val back = targetState == Page.Home || initialState == Page.Review
        val direction = if (back) -1 else 1
        val enter = slideInHorizontally(spring(.86f, 420f)) { direction * it / 3 } + fadeIn(tween(210)) +
            scaleIn(initialScale = if (back) .96f else .985f)
        val exit = slideOutHorizontally(spring(.86f, 420f)) { -direction * it / 4 } + fadeOut(tween(165))
        if (reduced) EnterTransition.None togetherWith ExitTransition.None
        else if (targetState in listOf(Page.Drives, Page.Review) || initialState in listOf(Page.Drives, Page.Review))
            (fadeIn(tween(150)) togetherWith fadeOut(tween(150))).using(null)
        else (enter togetherWith exit).using(null)
    }, label = "Page") { current ->
        if (current == Page.Home) {
            Spacer(Modifier.fillMaxSize())
            return@AnimatedContent
        }
        holder.SaveableStateProvider(current.name) {
            Box(Modifier.fillMaxSize().background(colors.bg).systemBarsPadding().imePadding(), Alignment.TopCenter) {
                Column(Modifier.widthIn(max = Space.maxWidth).fillMaxSize()) {
                    if (current == Page.Drives) DriveHeader(current.label, nav::back)
                    else if (current != Page.Review) Row(Modifier.padding(horizontal = Space.md, vertical = Space.sm).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        RoundButton(R.drawable.ic_arrow_left, "Back", filled = false, onClick = nav::back)
                        Label(current.label, Modifier.weight(1f), Type.title)
                        if (current == Page.Device) RoundButton(R.drawable.ic_plus, "Pair comma", filled = false) {
                            nav.open(Panel.Pair)
                        }
                    }
                    when (current) {
                        Page.Access -> AccessPage(state, nav)
                        Page.App -> ThemePage(state, app, nav)
                        Page.Device -> DevicePage(state, app, nav)
                        Page.Drives -> DrivesPage(state, nav)
                        Page.Places -> PlacesPage(state, app, nav)
                        Page.Review -> ReviewPage(state, app, nav)
                        else -> Unit
                    }
                }
            }
        }
    }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var shown by remember { mutableStateOf<Panel?>(null) }
    LaunchedEffect(nav.panel) {
        if (nav.panel != null) shown = nav.panel
        else {
            if (sheet.isVisible && !reduced) sheet.hide()
            shown = null
        }
    }
    val panel = shown
    if (panel != null) {
        val dismiss = { nav.panel = null }
        ModalBottomSheet(onDismissRequest = dismiss, sheetState = sheet,
            containerColor = colors.raised, contentColor = colors.text,
            shape = RoundedCornerShape(topStart = Space.xl, topEnd = Space.xl),
            dragHandle = { BottomSheetDefaults.DragHandle(color = colors.muted.copy(.42f)) }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = Space.gutter).padding(bottom = Space.xl)) {
                AnimatedContent(panel, transitionSpec = {
                    (fadeIn() + slideInHorizontally { it / 5 }) togetherWith fadeOut()
                }, label = "Detail") { target ->
                    Column(Modifier.fillMaxWidth()) {
                        when (target) {
                            Panel.Place -> PlaceDetail(nav.place, state, app, start)
                            Panel.Licenses -> Licenses()
                            Panel.Snapshot -> SnapshotPanel(state, app)
                            else -> DeviceDetail(target, state, app, nav, dismiss)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ScrollPage(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter)
        .padding(top = Space.sm, bottom = Space.xl), content = content)
}

@Composable
fun Section(name: String) {
    Spacer(Modifier.height(Space.gutter))
    Label(name, Type.label, colors.muted)
    Spacer(Modifier.height(Space.sm))
}

@Composable
fun SheetTitle(title: String, detail: String? = null) {
    Label(title, Type.title)
    if (detail != null) Label(detail, Type.detail, colors.muted)
    Spacer(Modifier.height(Space.lg))
}

@Composable
fun Entry(value: String, label: String, icon: Int = R.drawable.ic_search, sheet: Boolean = false,
          keyboard: KeyboardOptions = KeyboardOptions.Default, hidden: Boolean = false, change: (String) -> Unit) {
    val bg = if (sheet) colors.pressed else colors.raised
    TextField(value, { change(it.take(80)) }, Modifier.fillMaxWidth().clip(RoundedCornerShape(Space.lg)),
        singleLine = true, keyboardOptions = keyboard, textStyle = Type.body, placeholder = { Label(label, Type.detail, colors.muted) },
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        leadingIcon = { Glyph(icon, colors.muted, Space.gutter - Space.xs) },
        trailingIcon = if (value.isNotEmpty()) { { RoundButton(R.drawable.ic_x, "Clear", filled = false) { change("") } } }
                       else null,
        colors = TextFieldDefaults.colors(unfocusedContainerColor = bg, focusedContainerColor = bg,
            unfocusedTextColor = colors.text, focusedTextColor = colors.text,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
}

@Composable
fun CheckMark(active: Boolean) {
    AnimatedVisibility(active, enter = scaleIn(spring(.66f, 480f)) + fadeIn(), exit = scaleOut() + fadeOut()) {
        Glyph(R.drawable.ic_check, colors.ink)
    }
}
