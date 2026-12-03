package com.aluvorta.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

data class VortaRoast(
    val title: String,
    val roast: String,
    val jhalScore: Int,
    val mazaScore: Int,
    val chaosScore: Int,
    val isGemini: Boolean
)

class VortaPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("alu_vorta_prefs", Context.MODE_PRIVATE)
    fun getApiKey(): String = prefs.getString("gemini_key", "") ?: ""
    fun setApiKey(key: String) = prefs.edit().putString("gemini_key", key.trim()).apply()

    fun getDiscoveredCombos(): Set<String> = prefs.getStringSet("discovered", emptySet())?.toSet() ?: emptySet()
    fun markDiscovered(combo: String) {
        val next = getDiscoveredCombos().toMutableSet()
        next.add(combo)
        prefs.edit().putStringSet("discovered", next).apply()
    }
}

object VortaBrain {

    private val vortaNames = mapOf(
        "😂" to "Hashi", "😭" to "Kanna", "💀" to "Skully", "🔥" to "Agun",
        "🥶" to "Borof", "😍" to "Prem", "🤩" to "Star", "🤯" to "Blast",
        "😎" to "Hero", "🤡" to "Joker", "😈" to "Shoytan", "🥳" to "Party",
        "🥺" to "Doya", "😤" to "Raagi", "🫠" to "Gola", "🤪" to "Pagol",
        "👻" to "Bhoot", "👽" to "Alien", "🤖" to "Robo", "💩" to "Gobar",
        "👀" to "Chokh", "❤️" to "Dil", "💔" to "Chhaka", "🫶" to "Dost",
        "🥔" to "Alu", "🌶️" to "Morich", "🧅" to "Peyaj", "🍕" to "Pizza",
        "🍔" to "Burger", "🌮" to "Taco", "☕" to "Cha", "🍓" to "Berry",
        "🐱" to "Biral", "🐶" to "Kukur", "🐸" to "Beng", "🐼" to "Panda",
        "🦁" to "Shingho", "🦈" to "Shark", "🦖" to "Dino", "🦄" to "Unicorn",
        "👑" to "Raja", "💎" to "Heera", "💣" to "Boma", "🚀" to "Rocket",
        "⚡" to "Bijli", "🌈" to "Rong", "🌸" to "Phool", "🎉" to "Dhamaka"
    )

    private val roasts = listOf(
        "Extra shorisha tel & dry morich! One look and the group chat cries laughing.",
        "Mashed smoother than Sunday lunch alu vorta. Certified chef masterpiece!",
        "Warning: High jhal alert! Keep cold water nearby before sending this!",
        "Looks sweet like candy, hits like 5 green chilies at once!",
        "Pure 2 AM 'bhai ki obostha' sticker energy. 10 out of 10!",
        "Cooked with 100% chaotic playground energy. Way too fun to handle!",
        "Even Google Keyboard's chef started dancing after tasting this vorta.",
        "Bubbly, spicy, and completely unstoppable. Send it right now!"
    )

    suspend fun cookRoast(left: String, right: String, apiKey: String): VortaRoast =
        withContext(Dispatchers.IO) {
            if (apiKey.isNotBlank()) {
                val real = callGemini(left, right, apiKey)
                if (real != null) return@withContext real
            }
            return@withContext offlineRoast(left, right)
        }

    private fun offlineRoast(left: String, right: String): VortaRoast {
        val seed = abs((left + right).hashCode())
        val n1 = vortaNames[left] ?: "Special"
        val n2 = vortaNames[right] ?: "Masala"
        val title = if (left == right) "Double $n1 Vorta" else "$n1-$n2 Vorta"

        return VortaRoast(
            title = title,
            roast = roasts[seed % roasts.size],
            jhalScore = 40 + (seed % 61),
            mazaScore = 55 + ((seed / 5) % 46),
            chaosScore = 35 + ((seed / 11) % 66),
            isGemini = false
        )
    }

    private fun callGemini(left: String, right: String, apiKey: String): VortaRoast? {
        val models = listOf("gemini-3.8-flash", "gemini-3.5-flash-lite")
        val prompt = """
            In a playful joyful app called "Alu Vorta", two emojis were mashed together: $left + $right.
            Return ONLY valid JSON with these exact keys:
            {"title":"funny 2-3 word Vorta dish name","roast":"one hilarious joyful short sentence about this mashup","jhal":88,"maza":95,"chaos":75}
        """.trimIndent()

        for (model in models) {
            try {
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 6000
                    readTimeout = 8000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("x-goog-api-key", apiKey)
                }

                val body = JSONObject().apply {
                    put("contents", JSONArray().put(
                        JSONObject().put("parts", JSONArray().put(
                            JSONObject().put("text", prompt)
                        ))
                    ))
                }.toString()

                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

                if (conn.responseCode == 200) {
                    val raw = conn.inputStream.bufferedReader().readText()
                    val text = JSONObject(raw)
                        .getJSONArray("candidates")
                        .getJSONObject(0)
                        .getJSONObject("content")
                        .getJSONArray("parts")
                        .getJSONObject(0)
                        .getString("text")

                    val s = text.indexOf('{')
                    val e = text.lastIndexOf('}')
                    if (s >= 0 && e > s) {
                        val obj = JSONObject(text.substring(s, e + 1))
                        return VortaRoast(
                            title = obj.optString("title", "Special Alu Vorta"),
                            roast = obj.optString("roast", "Too joyful to explain!"),
                            jhalScore = obj.optInt("jhal", 80).coerceIn(10, 100),
                            mazaScore = obj.optInt("maza", 90).coerceIn(10, 100),
                            chaosScore = obj.optInt("chaos", 75).coerceIn(10, 100),
                            isGemini = true
                        )
                    }
                }
            } catch (_: Exception) {}
        }
        return null
    }
}
