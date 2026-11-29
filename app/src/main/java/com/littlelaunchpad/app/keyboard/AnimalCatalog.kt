package com.littlelaunchpad.app.keyboard

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/**
 * One assignable key from KeyBoardPlayGround.json. [image] and [sounds] are paths relative
 * to [AnimalCatalog.ASSET_DIR].
 */
data class AnimalEntry(
    val keyLabel: String,
    val name: String,
    val image: String?,
    /** Shown while [image] is null: a short text picture such as an emoji. */
    val placeholder: String?,
    val sounds: List<String>,
)

/** Reads the editable animal assignments in assets/02_KeyboardPlayGround. */
object AnimalCatalog {
    const val ASSET_DIR = "02_KeyboardPlayGround"
    const val CONFIG_FILE = "KeyBoardPlayGround.json"
    private const val TAG = "AnimalCatalog"

    /** Every valid entry, keyed by its property name. A broken file yields no entries. */
    fun load(assets: AssetManager): Map<String, AnimalEntry> = try {
        val text = assets.open("$ASSET_DIR/$CONFIG_FILE").bufferedReader(Charsets.UTF_8).use { it.readText() }
        parse(text)
    } catch (e: IOException) {
        Log.e(TAG, "Cannot read $CONFIG_FILE", e)
        emptyMap()
    } catch (e: JSONException) {
        Log.e(TAG, "$CONFIG_FILE is not valid JSON", e)
        emptyMap()
    }

    /**
     * Parses the configuration. An entry without a name is skipped. `sound` may be one path or
     * a list of paths. Paths may not leave the asset folder.
     */
    fun parse(json: String): Map<String, AnimalEntry> {
        val root = JSONObject(json)
        val result = LinkedHashMap<String, AnimalEntry>()
        for (key in root.keys()) {
            val item = root.optJSONObject(key) ?: continue
            val name = item.optNonBlankString("name") ?: continue
            result[key] = AnimalEntry(
                keyLabel = item.optNonBlankString("keyLabel") ?: key,
                name = name,
                image = item.optNonBlankString("image")?.takeIf(::isSafePath),
                placeholder = item.optNonBlankString("placeholder"),
                sounds = item.soundPaths().filter(::isSafePath),
            )
        }
        return result
    }

    /** Decodes [path] no larger than [maxSide] pixels on its longer side, or null on failure. */
    fun loadImage(assets: AssetManager, path: String, maxSide: Int): Bitmap? = try {
        val full = "$ASSET_DIR/$path"
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        assets.open(full).use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        assets.open(full).use { BitmapFactory.decodeStream(it, null, options) }
    } catch (e: IOException) {
        Log.w(TAG, "Missing picture $path", e)
        null
    }

    private fun JSONObject.optNonBlankString(name: String): String? =
        if (isNull(name)) null else optString(name).trim().takeIf { it.isNotEmpty() }

    private fun JSONObject.soundPaths(): List<String> {
        val value = opt("sound")
        return when (value) {
            is JSONArray -> (0 until value.length()).mapNotNull { i ->
                value.optString(i).trim().takeIf { it.isNotEmpty() && !value.isNull(i) }
            }
            is String -> listOfNotNull(value.trim().takeIf { it.isNotEmpty() })
            else -> emptyList()
        }
    }

    private fun isSafePath(path: String): Boolean =
        !path.startsWith("/") && path.split('/', '\\').none { it == ".." }
}
