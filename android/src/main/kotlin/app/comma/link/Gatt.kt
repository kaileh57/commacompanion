package app.comma.link

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.coroutines.resume

/**
 * One Bluetooth LE connection to sunnypilot's link service (`system/ble/bluetooth_manager.py`). The phone writes
 * frames to RX and reads the comma's frames from TX notifications. Frames go one at a time: each waits for the
 * stack to take the last.
 */
@SuppressLint("MissingPermission")
internal class Gatt private constructor(private val context: Context, val device: BluetoothDevice) {
    private var gatt: BluetoothGatt? = null
    private var rx: BluetoothGattCharacteristic? = null
    private val ready = CompletableDeferred<Int>()
    private val written = Channel<Int>(Channel.CONFLATED)
    private val closed = CompletableDeferred<Unit>()
    lateinit var wire: Wire
        private set

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, state: Int) {
            if (state == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                g.requestMtu(MTU)
            } else fail("disconnected ($status)")
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            wire.maxFrame = (if (status == BluetoothGatt.GATT_SUCCESS) mtu else Frames.MTU_MIN) - 3
            if (!g.discoverServices()) fail("discovery")
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val service = g.getService(SERVICE) ?: return fail("no link service")
            rx = service.getCharacteristic(RX)
            val tx = service.getCharacteristic(TX)
            if (rx == null || tx == null) return fail("no link characteristics")
            g.setCharacteristicNotification(tx, true)
            val cccd = tx.getDescriptor(CCCD) ?: return fail("no notify descriptor")
            val on = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(cccd, on)
            else @Suppress("DEPRECATION") { cccd.value = on; g.writeDescriptor(cccd) }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) ready.complete(wire.maxFrame) else fail("notify ($status)")
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            written.trySend(status)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (c.uuid == TX) wire.onFrame(value)
        }

        @Deprecated("Before API 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < 33 && c.uuid == TX) wire.onFrame(c.value)
        }
    }

    private fun fail(why: String) {
        Log.i(TAG, "link closed: $why")
        ready.completeExceptionally(LinkError(why))
        if (::wire.isInitialized) wire.close(LinkError("disconnected"))
        closed.complete(Unit)
        gatt?.close()
        gatt = null
    }

    private suspend fun open(linkId: Int) {
        wire = Wire(linkId, ::write)
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        withTimeoutOrNull(CONNECT_MS) { ready.await() } ?: throw LinkError("the comma did not connect")
    }

    private suspend fun write(frame: ByteArray) {
        val g = gatt ?: throw LinkError("disconnected")
        val c = rx ?: throw LinkError("disconnected")
        repeat(BUSY_TRIES) {
            val queued = if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(c, frame, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == BluetoothStatusCodes.SUCCESS
            } else @Suppress("DEPRECATION") {
                c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                c.value = frame
                g.writeCharacteristic(c)
            }
            if (queued) {
                val status = withTimeoutOrNull(WRITE_MS) { written.receive() } ?: throw LinkError("write timed out")
                if (status != BluetoothGatt.GATT_SUCCESS) throw LinkError("write failed ($status)")
                return
            }
            delay(BUSY_MS)
        }
        throw LinkError("the Bluetooth stack is busy")
    }

    suspend fun awaitClosed() = closed.await()

    fun close() {
        gatt?.disconnect()
        fail("closed by the phone")
    }

    companion object {
        private const val TAG = "CommaLink"
        val SERVICE: UUID = UUID.fromString("6530b12c-c8cc-4b5c-a767-5b842c630dfa")
        val RX: UUID = UUID.fromString("a8b19254-6b8c-4074-8846-40b50f7f9583")
        val TX: UUID = UUID.fromString("936a1543-21ef-40a0-9318-201db2f992f7")
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val MTU = 517
        private const val CONNECT_MS = 20_000L
        private const val SCAN_MS = 15_000L
        private const val WRITE_MS = 5_000L
        private const val BUSY_TRIES = 50
        private const val BUSY_MS = 20L

        fun adapter(context: Context): BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

        /** The nearest comma advertising the link service. Its advertisement carries no name, only the service. */
        suspend fun scan(context: Context): BluetoothDevice {
            val scanner = adapter(context)?.takeIf { it.isEnabled }?.bluetoothLeScanner ?: throw LinkError("Bluetooth is off")
            return withTimeoutOrNull(SCAN_MS) {
                suspendCancellableCoroutine { waiting ->
                    val cb = object : ScanCallback() {
                        override fun onScanResult(type: Int, result: ScanResult) {
                            scanner.stopScan(this)
                            if (waiting.isActive) waiting.resume(result.device)
                        }

                        override fun onScanFailed(code: Int) {
                            if (waiting.isActive) waiting.resumeWith(Result.failure(LinkError("scan failed ($code)")))
                        }
                    }
                    waiting.invokeOnCancellation { runCatching { scanner.stopScan(cb) } }
                    scanner.startScan(listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE)).build()),
                        ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
                }
            } ?: throw LinkError("No comma nearby")
        }

        /** Connects to [device], or to the first comma a scan finds. */
        suspend fun connect(context: Context, device: BluetoothDevice?, linkId: Int): Gatt {
            val target = device ?: scan(context)
            return Gatt(context, target).also {
                try {
                    it.open(linkId)
                } catch (e: Exception) {
                    it.close()
                    throw e
                }
            }
        }
    }
}
