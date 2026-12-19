package com.smartwake.app

import com.smartwake.shared.WakeSessionLog
import com.smartwake.shared.WakeTriggerReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object GeminiSleepAdvisor {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun generateSleepExplanation(
        apiKey: String,
        log: WakeSessionLog?,
        healthSleep: SamsungHealthSleepSummary?
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Add your Gemini API key in Settings first."))
        }
        if (log == null && healthSleep == null) {
            return@withContext Result.failure(IllegalStateException("No sleep or wake telemetry available yet."))
        }

        val prompt = buildPrompt(log, healthSleep)
        val body = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject {
                            put("text", JsonPrimitive(prompt))
                        })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("temperature", JsonPrimitive(0.4))
                put("maxOutputTokens", JsonPrimitive(320))
            })
        }.toString()

        runCatching {
            val models = listOf("gemini-3.5-flash-lite", "gemini-3.5-flash")
            var lastError: String? = null
            for (model in models) {
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 20_000
                    readTimeout = 20_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("x-goog-api-key", cleanKey)
                }
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                conn.disconnect()

                if (code !in 200..299) {
                    val errMsg = runCatching {
                        json.parseToJsonElement(raw).jsonObject["error"]
                            ?.jsonObject?.get("message")?.jsonPrimitive?.content
                    }.getOrNull() ?: "HTTP $code"
                    lastError = "Gemini API error: $errMsg"
                    if (code == 404 || errMsg.contains("no longer available", ignoreCase = true) ||
                        errMsg.contains("not found", ignoreCase = true)
                    ) {
                        continue
                    }
                    error(lastError)
                }

                val root = json.parseToJsonElement(raw).jsonObject
                val candidates = root["candidates"] as? JsonArray ?: error("Empty response from Gemini.")
                val first = candidates.firstOrNull()?.jsonObject ?: error("No response candidate.")
                val parts = first["content"]?.jsonObject?.get("parts")?.jsonArray
                    ?: error("Missing content parts.")
                val text = parts.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.content }
                    .joinToString("\n")
                    .trim()
                if (text.isBlank()) error("Gemini returned an empty explanation.")
                return@runCatching text
            }
            error(lastError ?: "Gemini request failed.")
        }
    }

    private fun buildPrompt(log: WakeSessionLog?, healthSleep: SamsungHealthSleepSummary?): String {
        val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        return buildString {
            appendLine("You are a concise, science-grounded sleep coach analyzing one night's sleep data.")
            appendLine("Give a clear 3-bullet summary (Sleep Quality, Wake Window & Timing, One Practical Tip) in under 120 words. Plain text only, no markdown headers.")
            appendLine()
            if (healthSleep != null) {
                appendLine("Samsung Health (${healthSleep.sourceName}):")
                appendLine("- Window: ${timeFmt.format(Date(healthSleep.startTimeMs))} to ${timeFmt.format(Date(healthSleep.endTimeMs))}")
                appendLine("- Total sleep: ${healthSleep.totalMinutes / 60}h ${healthSleep.totalMinutes % 60}m")
                appendLine("- Stages: Deep ${healthSleep.deepMinutes}m, Light ${healthSleep.lightMinutes}m, REM ${healthSleep.remMinutes}m, Awake ${healthSleep.awakeMinutes}m")
                if (healthSleep.avgHrBpm > 0) {
                    appendLine("- Overnight HR: avg ${healthSleep.avgHrBpm} bpm (min ${healthSleep.minHrBpm}, max ${healthSleep.maxHrBpm})")
                }
            }
            if (log != null) {
                val reasonStr = when (log.triggerReason) {
                    WakeTriggerReason.LIGHT_SLEEP_DETECTED -> "Light sleep detected early"
                    WakeTriggerReason.HARD_DEADLINE_FAILSAFE -> "Reached target deadline"
                    WakeTriggerReason.SNOOZE_DEADLINE -> "Snooze wake"
                }
                appendLine("SmartWake Watch Telemetry:")
                appendLine("- Trigger: $reasonStr at ${timeFmt.format(Date(log.triggeredTimeMs))} (target ${timeFmt.format(Date(log.targetTimeMs))})")
                if (log.sleepDetectedAtMs > 0L) {
                    appendLine("- Stillness sleep onset detected at ${timeFmt.format(Date(log.sleepDetectedAtMs))}, max stillness ${log.stillnessMinutes}m")
                }
                if (log.baselineHrBpm > 0f) {
                    appendLine("- Baseline HR: ${log.baselineHrBpm.toInt()} bpm")
                }
                appendLine("- Watch window epochs (${log.epochs.size}): Deep=${log.deepEpochs}, Light=${log.lightEpochs}, REM-likely=${log.remEpochs}, Awake=${log.awakeEpochs}")
                appendLine("- User dismissed alarm: ${log.wasDismissedByUser}")
            }
        }
    }
}
