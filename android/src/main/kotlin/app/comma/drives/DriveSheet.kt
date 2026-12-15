package app.comma.drives

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import app.comma.ui.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DriveSheet(close: () -> Unit, scrolling: Boolean = true, content: @Composable ColumnScope.(() -> Unit) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var closing by remember { mutableStateOf(false) }
    val reduced = LocalReduced.current
    LaunchedEffect(closing) {
        if (closing) {
            if (sheet.isVisible && !reduced) sheet.hide()
            close()
        }
    }
    ModalBottomSheet(onDismissRequest = close, sheetState = sheet, containerColor = colors.raised,
        contentColor = colors.text, shape = RoundedCornerShape(topStart = Space.xl, topEnd = Space.xl),
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.muted.copy(.42f)) }) {
        val scroll = if (scrolling) Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(Modifier.fillMaxWidth().then(scroll)
            .padding(horizontal = Space.gutter).padding(bottom = Space.xl)) {
            content { closing = true }
        }
    }
}
