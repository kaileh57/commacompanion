package app.comma.devices

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import app.comma.R
import app.comma.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Notice { Vehicles, Lucide, Maps, Crypto }

@Composable
internal fun LicensesRow(open: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = Space.row).clickable(role = Role.Button, onClick = open),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.lg)) {
        Glyph(R.drawable.ic_file_text)
        Label("Licenses", modifier = Modifier.weight(1f))
        Glyph(R.drawable.ic_chevron_right, colors.muted, Space.lg)
    }
}

@Composable
internal fun Licenses() {
    val assets = LocalContext.current.assets
    var selected by rememberSaveable { mutableStateOf(Notice.Vehicles) }
    val notices by produceState<Map<Notice, String>>(emptyMap(), assets) {
        value = withContext(Dispatchers.IO) {
            Notice.entries.associateWith { notice ->
                assets.open("licenses/${notice.name}.txt").bufferedReader().use { it.readText() }
            }
        }
    }
    SheetTitle("Licenses")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.gutter)) {
        Notice.entries.forEach { tab ->
            val current = selected == tab
            Box(Modifier.sizeIn(minHeight = Space.hit, minWidth = Space.hit)
                .selectable(current, role = Role.Tab) { selected = tab }, Alignment.CenterStart) {
                Label(tab.name, Type.action, if (current) colors.text else colors.muted)
            }
        }
    }
    Spacer(Modifier.height(Space.md))
    val notice = notices[selected] ?: return
    if (selected == Notice.Vehicles) Vehicles(notice)
    else SelectionContainer {
        Text(remember(notice) { paragraphs(notice) }, style = Type.detail, color = colors.text)
    }
}

/** Reflow the original line-wrapped notices for the phone. Keep paragraph and heading breaks. */
private fun paragraphs(notice: String): String = notice.trim().lineSequence()
    .map { it.trim() }.filterNot { it.matches(Regex("-{3,}")) }.joinToString("\n")
    .split(Regex("\n{2,}")).joinToString("\n\n") { block ->
        val lines = block.lines()
        if (lines.first().length < 32 && lines.first().none(Char::isLowerCase) && lines.size > 1)
            lines.first() + "\n" + lines.drop(1).joinToString(" ")
        else lines.joinToString(" ")
    }

private data class Credit(val title: String, val artist: String, val url: String, val changes: String)

private fun parseCredit(section: String): Credit? {
    val fields = section.lines().drop(1).associate { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
    return Credit(fields["Title"] ?: return null, fields["Author"]?.substringBefore(" (") ?: return null,
        fields["Source"] ?: return null, fields["Changes"] ?: return null)
}

@Composable
private fun Vehicles(text: String) {
    val sections = remember(text) { text.trim().split(Regex("\\n\\s*\\n")) }
    val credits = remember(sections) { sections.filter { it.lineSequence().first().endsWith(".glb") }.mapNotNull(::parseCredit) }
    val open = LocalUriHandler.current
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    if (credits.isEmpty()) {
        Text(text, style = Type.detail, color = colors.text)
        return
    }
    val license = sections.first { "creativecommons.org" in it }.substringAfter('(').substringBefore(')')
    Item(R.drawable.ic_external_link, "Creative Commons", "Attribution 4.0 International", end = {}) {
        open.openUri(license)
    }
    Spacer(Modifier.height(Space.md))
    credits.forEach { credit ->
        val active = expanded == credit.url
        Rule()
        Row(Modifier.fillMaxWidth().heightIn(min = Space.row).clickable(role = Role.Button) {
            expanded = if (active) null else credit.url
        }.padding(vertical = Space.sm), horizontalArrangement = Arrangement.spacedBy(Space.md),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(credit.title, style = Type.body, color = colors.text)
                Text(credit.artist, style = Type.detail, color = colors.muted)
            }
            Glyph(if (active) R.drawable.ic_chevron_down else R.drawable.ic_chevron_right, colors.muted, Space.lg)
        }
        AnimatedVisibility(active, enter = expandVertically(tween(150)) + fadeIn(tween(150)),
            exit = shrinkVertically(tween(150)) + fadeOut(tween(150))) {
            Column {
                val split = " Dimension reference at "
                Text(credit.changes.substringBefore(split), style = Type.detail, color = colors.muted)
                Item(R.drawable.ic_external_link, "Original model", compact = true, end = {}) {
                    open.openUri(credit.url)
                }
                if (split in credit.changes) {
                    Item(R.drawable.ic_external_link, "Dimensions", compact = true, end = {}) {
                        open.openUri(credit.changes.substringAfter(split))
                    }
                }
            }
        }
    }
}
