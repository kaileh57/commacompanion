package app.comma.drives

import android.content.*
import androidx.core.net.toUri
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Environment
import android.provider.MediaStore
import app.comma.CompanionApp
import app.comma.R
import app.comma.core.*
import app.comma.ui.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class Lens(val clip: Int) { Road(R.raw.road), Wide(R.raw.wide), Driver(R.raw.driver) }

suspend fun snapshot(context: Context, stamp: Long, lens: Lens): Bitmap? = withContext(Dispatchers.IO) {
    MediaMetadataRetriever().use { reader ->
        reader.setDataSource(context, "android.resource://${context.packageName}/${lens.clip}".toUri())
        reader.getFrameAtTime(stamp.mod(Timeline.CLIP_MS) * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
    }
}

private fun CompanionApp.publish(name: String, mime: String, folder: String, write: (OutputStream) -> Unit) {
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/comma")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val collection = when (folder) {
        Environment.DIRECTORY_MOVIES -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        Environment.DIRECTORY_PICTURES -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
    }
    val uri = checkNotNull(contentResolver.insert(collection, values))
    try {
        checkNotNull(contentResolver.openOutputStream(uri)).use(write)
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        check(contentResolver.update(uri, values, null, null) == 1)
    } catch (e: Exception) {
        contentResolver.delete(uri, null, null)
        throw e
    }
}

fun CompanionApp.exportPicture(image: Bitmap, timestamp: Long) = export("Pictures") {
    publish("comma-$timestamp.jpg", "image/jpeg", Environment.DIRECTORY_PICTURES) {
        check(image.compress(Bitmap.CompressFormat.JPEG, 95, it))
    }
}

private val RecordingFile.clip get() = when (this) {
    RecordingFile.Road -> Lens.Road.clip
    RecordingFile.Wide -> Lens.Wide.clip
    RecordingFile.Driver -> Lens.Driver.clip
    RecordingFile.Log -> error("Logs have no video")
}

private fun OutputStream.log(drive: Drive, segment: Int) {
    val writer = bufferedWriter()
    val from = segment * 60_000L
    val end = minOf(from + 60_000L, drive.durationMs)
    for (ms in from until end step 500L) {
        val fraction = ms.toFloat() / drive.durationMs
        val sample = Timeline.sample((fraction * Timeline.CLIP_MS).toLong())
        writer.appendLine(JSONObject().put("demo", true).put("route", drive.id).put("offsetMs", ms)
            .put("mph", sample.mph).put("steeringAngleDeg", sample.steering)
            .put("state", drive.stateAt(fraction)?.label ?: "Manual").toString())
    }
    writer.flush()
}

/** The demo has one 16 s excerpt per lens. Store it just once even for a many-segment archive. */
internal fun CompanionApp.download(drive: Drive, segments: IntRange, files: List<RecordingFile>) {
    val file = files.singleOrNull()
    val prefix = "comma-${drive.timestamp}-${segments.first}"
    if (segments.first == segments.last && file != null && !file.log) {
        export("Movies") {
            publish("$prefix-${file.name}.mp4", "video/mp4", Environment.DIRECTORY_MOVIES) { dst ->
                resources.openRawResource(file.clip).use { it.copyTo(dst) }
            }
        }
    } else export("Downloads") {
        if (segments.first == segments.last && file == RecordingFile.Log) {
            publish("$prefix.jsonl", "application/x-ndjson", Environment.DIRECTORY_DOWNLOADS) {
                it.log(drive, segments.first)
            }
        } else {
            publish("$prefix-${segments.last}.zip", "application/zip", Environment.DIRECTORY_DOWNLOADS) { output ->
                ZipOutputStream(output.buffered()).use { archive ->
                    fun entry(name: String, write: () -> Unit) {
                        archive.putNextEntry(ZipEntry(name))
                        write()
                        archive.closeEntry()
                    }
                    entry("drive.json") {
                        val data = JSONObject().put("demo", true).put("route", drive.id)
                            .put("firstSegment", segments.first).put("lastSegment", segments.last)
                            .put("excerptMs", Timeline.CLIP_MS)
                        archive.write(data.toString().toByteArray())
                    }
                    for (kind in files) {
                        if (kind.log) for (s in segments) {
                            entry("segment-$s.jsonl") { archive.log(drive, s) }
                        } else entry("${kind.name}.mp4") {
                            resources.openRawResource(kind.clip).use { it.copyTo(archive) }
                        }
                    }
                }
            }
        }
    }
}

// Application-owned scope lets a small local file finish copying after dismissing a sheet.
private val exports = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private fun CompanionApp.export(folder: String, block: () -> Unit) {
    exports.launch {
        try {
            block()
            message("Saved to $folder/comma")
        } catch (_: Exception) {
            message("Export failed")
        }
    }
}

fun Context.shareDrive(drive: Drive, metric: Boolean) {
    val summary = "${drive.title} · ${distance(drive.meters, metric)} · ${drive.engagement}% engaged"
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, "$summary\ncomma-demo://drive/${drive.id}")
        putExtra(Intent.EXTRA_SUBJECT, "comma · Demo drive")
    }
    startActivity(Intent.createChooser(send, "Share drive"))
}
