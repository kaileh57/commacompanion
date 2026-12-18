package app.comma.devices

import android.Manifest
import android.app.Activity
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext

/** What the comma's Bluetooth link needs: Nearby devices from Android 12, precise location before it. */
internal val bluetoothPermissions = if (Build.VERSION.SDK_INT >= 31)
    arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

/** [denied] is true once the driver turned the permission down; [ask] asks again, or opens the app's settings. */
internal class BluetoothAsk(val denied: Boolean, val ask: () -> Unit)

@Composable
internal fun rememberBluetoothAsk(granted: () -> Unit): BluetoothAsk {
    val context = LocalContext.current
    var denied by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(RequestMultiplePermissions()) { result ->
        denied = !result.values.all { it }
        if (!denied) granted()
    }
    return BluetoothAsk(denied) {
        // A sheet's context wraps the activity rather than being it.
        val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }.firstNotNullOfOrNull { it as? Activity }
        // After a second refusal Android shows no dialog at all, so the app's own settings are the way left.
        if (denied && activity != null && bluetoothPermissions.none { activity.shouldShowRequestPermissionRationale(it) }) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)))
        } else launcher.launch(bluetoothPermissions)
    }
}
