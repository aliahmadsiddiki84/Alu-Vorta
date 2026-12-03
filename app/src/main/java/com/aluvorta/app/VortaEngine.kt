package com.aluvorta.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.BreakIterator
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

data class VortaBlendResult(
    val bitmap: Bitmap,
    val isOfficialGboard: Boolean
)

data class GboardSuggestion(
    val left: String,
    val right: String,
    val bitmap: Bitmap
)

enum class EmojiTab(val title: String, val emojis: List<String>) {
    ALL(
        "All",
        listOf(
            "😂", "😭", "💀", "🔥", "🥶", "😍", "🤩", "🤯",
            "😎", "🤡", "😈", "🥳", "🥺", "😤", "🫠", "🤪",
            "👻", "👽", "🤖", "💩", "👀", "❤️", "💔", "🫶",
            "🥔", "🌶️", "🧅", "🍕", "🍔", "🌮", "☕", "🍓",
            "🐱", "🐶", "🐸", "🐼", "🦁", "🦈", "🦖", "🦄",
            "👑", "💎", "💣", "🚀", "⚡", "🌈", "🌸", "🎉"
        )
    ),
    FACES(
        "Faces",
        listOf(
            "😂", "😭", "💀", "😍", "🤩", "🤯", "🥶", "🥵",
            "😎", "🤡", "😈", "🥳", "🥺", "😤", "🫠", "🤪",
            "😇", "😡", "😴", "🤢", "🤠", "🤫", "🤔", "😱"
        )
    ),
    SPICE(
        "Food",
        listOf(
            "🥔", "🌶️", "🧅", "🧄", "🍋", "🍕", "🍔", "🌮",
            "🍟", "🍩", "☕", "🍓", "🥑", "🍉", "🧀", "🍜",
            "🍌", "🍍", "🍪", "🧁", "🍯", "🥥", "🍗", "🥟"
        )
    ),
    BEASTS(
        "Beasts",
        listOf(
            "🐱", "🐶", "🐸", "🦊", "🐼", "🦁", "🦈", "🐝",
            "🦋", "🦖", "🦄", "🐙", "🐉", "🐒", "🐧", "🐢",
            "👻", "👽", "🤖", "💩", "🎃", "🧙", "🥷", "👾"
        )
    ),
    VIBES(
        "Vibes",
        listOf(
            "🔥", "❤️", "💔", "🫶", "👀", "🧠", "👑", "💎",
            "💣", "🚀", "⚡", "🌈", "🌸", "🌟", "🎵", "🎮",
            "🎉", "💤", "🕶️", "🎩", "🛸", "🌵", "🍄", "⚽"
        )
    )
}

object VortaSound {
    fun playPopChime() {
        thread(start = true, isDaemon = true) {
            var track: AudioTrack? = null
            try {
                val sr = 22050
                val count = (sr * 0.24).toInt()
                val pcm = ShortArray(count)
                val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
                for (i in 0 until count) {
                    val t = i.toDouble() / sr
                    val noteIdx = ((i * notes.size) / count).coerceIn(0, notes.lastIndex)
                    val localT = t - (noteIdx * 0.06)
                    val env = exp(-localT.coerceAtLeast(0.0) * 18.0)
                    val wave = sin(2.0 * PI * notes[noteIdx] * t)
                    pcm[i] = (wave * env * 14000.0).toInt().toShort()
                }
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sr)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(count * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, count)
                track.play()
                Thread.sleep(280)
            } catch (_: Exception) {
            } finally {
                try {
                    track?.stop()
                    track?.release()
                } catch (_: Exception) {}
            }
        }
    }
}

object VortaEngine {

    private val stickerCache = ConcurrentHashMap<String, Bitmap>()

    private val gboardPartners = listOf(
        "🔥", "💀", "😭", "😍", "🥶", "🤡", "❤️", "😎", "🤯", "🥳", "😈", "💩", "🥺", "👀", "🎉"
    )

    fun extractFirstEmoji(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ""
        val iterator = BreakIterator.getCharacterInstance()
        iterator.setText(trimmed)
        val start = iterator.first()
        val end = iterator.next()
        return if (end != BreakIterator.DONE) trimmed.substring(start, end) else trimmed.take(2)
    }

    suspend fun blendEmojis(left: String, right: String): VortaBlendResult = withContext(Dispatchers.IO) {
        val official = fetchGboardSticker(left, right) ?: fetchGboardSticker(right, left)
        if (official != null) {
            return@withContext VortaBlendResult(official, isOfficialGboard = true)
        }
        return@withContext VortaBlendResult(createLocalVortaMash(left, right), isOfficialGboard = false)
    }

    suspend fun loadGboardStripFor(baseEmoji: String): List<GboardSuggestion> = withContext(Dispatchers.IO) {
        val candidates = (listOf(baseEmoji) + gboardPartners.filter { it != baseEmoji }).take(9)
        coroutineScope {
            candidates.map { partner ->
                async {
                    val bmp = fetchGboardSticker(baseEmoji, partner) ?: fetchGboardSticker(partner, baseEmoji)
                    if (bmp != null) GboardSuggestion(baseEmoji, partner, bmp) else null
                }
            }.awaitAll().filterNotNull()
        }
    }

    private fun fetchGboardSticker(e1: String, e2: String): Bitmap? {
        val key = "${e1}_$e2"
        stickerCache[key]?.let { return it }

        return try {
            val u1 = URLEncoder.encode(e1, "UTF-8")
            val u2 = URLEncoder.encode(e2, "UTF-8")
            val url = URL("https://emojik.vercel.app/s/${u1}_${u2}?size=512")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 5000
                setRequestProperty("User-Agent", "AluVorta/1.0")
            }
            if (conn.responseCode == 200 && (conn.contentType ?: "").contains("image")) {
                conn.inputStream.use { stream ->
                    val bmp = BitmapFactory.decodeStream(stream)
                    if (bmp != null) {
                        if (stickerCache.size > 90) stickerCache.clear()
                        stickerCache[key] = bmp
                        return bmp
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun createLocalVortaMash(left: String, right: String): Bitmap {
        val size = 512
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                size / 2f, size / 2f, 230f,
                intArrayOf(
                    Color.argb(215, 254, 240, 138),
                    Color.argb(150, 244, 114, 182),
                    Color.argb(0, 255, 255, 255)
                ),
                floatArrayOf(0f, 0.56f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(size / 2f, size / 2f, 230f, glowPaint)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 56, 189, 248)
            style = Paint.Style.STROKE
            strokeWidth = 8f
        }
        canvas.drawCircle(size / 2f, size / 2f, 188f, ringPaint)

        val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 260f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(left, size / 2f - 18f, size / 2f + 98f, mainPaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 148f
            textAlign = Paint.Align.CENTER
        }
        canvas.save()
        canvas.rotate(15f, size * 0.69f, size * 0.34f)
        canvas.drawText(right, size * 0.69f, size * 0.40f, subPaint)
        canvas.restore()

        val miniPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 84f
            textAlign = Paint.Align.CENTER
            alpha = 215
        }
        canvas.drawText(right, size * 0.24f, size * 0.78f, miniPaint)

        return bmp
    }

    fun shareSticker(context: Context, bitmap: Bitmap, title: String) {
        val dir = File(context.cacheDir, "stickers").apply { mkdirs() }
        val file = File(dir, "alu_vorta_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "Made in Alu Vorta: $title")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(sendIntent, "Share Alu Vorta Sticker"))
    }

    fun saveToGallery(context: Context, bitmap: Bitmap): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "AluVorta_${System.currentTimeMillis()}.png")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/AluVorta")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } else {
                val dir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: return false
                val file = File(dir, "AluVorta_${System.currentTimeMillis()}.png")
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                true
            }
        } catch (_: Exception) {
            false
        }
    }
}
