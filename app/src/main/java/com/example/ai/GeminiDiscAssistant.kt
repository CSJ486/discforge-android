package com.example.ai

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "GeminiDiscAssistant"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

data class DiscRecommendation(
    val suggestedVolumeLabel: String,
    val recommendedPreset: String,
    val recommendedCapacity: String,
    val reasoning: String
)

sealed interface AiAssistantState {
    data object Idle : AiAssistantState
    data object Loading : AiAssistantState
    data class Streaming(val text: String) : AiAssistantState
    data class Success(val text: String) : AiAssistantState
    data class Error(val message: String) : AiAssistantState
}

class GeminiDiscAssistant {

    private val systemPrompt = content {
        text(
            "You are DiscForge Assistant, an expert optical disc authoring engineer specializing in " +
                "ISO 9660 (Level 1/2/3), Joliet, Rock Ridge, El Torito bootable discs, ECMA-167 UDF (1.02–2.60), " +
                "Hybrid/Bridge formats, VCD 2.0/SVCD, DVD-Video, and CD/DVD/Blu-ray sector geometry. " +
                "Provide concise, accurate, actionable guidance."
        )
    }

    // General / deep reasoning model (gemini-4-hydrogen, LOW thinking) + automatic failover
    private val primaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            systemInstruction = systemPrompt,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    // Ultra-fast low-latency model (gemini-3.5-flash-lite, MINIMAL thinking)
    private val fastLiteModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            systemInstruction = systemPrompt,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
    }

    private val recommendationSchema = Schema.obj(
        properties = mapOf(
            "suggestedVolumeLabel" to Schema.string(description = "Uppercase ISO/UDF compatible label, max 16 chars"),
            "recommendedPreset" to Schema.string(description = "Recommended filesystem such as ISO 9660 + Joliet or UDF 2.01"),
            "recommendedCapacity" to Schema.string(description = "Recommended disc preset such as CD-R 700 MB or DVD-5 4.7 GB"),
            "reasoning" to Schema.string(description = "2 sentence engineering rationale")
        )
    )

    private fun buildStructuredModel(modelName: String, level: ThinkingLevel): GenerativeModel {
        return Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = systemPrompt,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = recommendationSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )
    }

    private val primaryStructuredModel by lazy {
        buildStructuredModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackStructuredModel by lazy {
        buildStructuredModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) || TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel = primaryModel,
        fallback: GenerativeModel = fastLiteModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; falling back to gemini-3.5-flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary model transient error; falling back to gemini-3.5-flash-lite", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun streamQuickAdvice(
        prompt: String,
        lowLatencyOnly: Boolean = false,
        onChunk: (String) -> Unit
    ): String {
        val modelToUse = if (lowLatencyOnly) fastLiteModel else primaryModel
        return if (lowLatencyOnly) {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                val acc = StringBuilder()
                modelToUse.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        acc.append(delta)
                        onChunk(acc.toString())
                    }
                }
                acc.toString()
            }
        } else {
            runWithFallback { model ->
                val acc = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        acc.append(delta)
                        onChunk(acc.toString())
                    }
                }
                acc.toString()
            }
        }
    }

    suspend fun analyzeProjectStructured(
        projectName: String,
        fileCount: Int,
        usedBytesFormatted: String,
        sampleFilenames: List<String>,
        currentFs: String
    ): DiscRecommendation {
        val prompt = buildString {
            appendLine("Analyze this optical disc project and recommend the optimal filesystem, disc preset, and volume label:")
            appendLine("Project: $projectName")
            appendLine("Files: $fileCount, Total payload: $usedBytesFormatted")
            appendLine("Current filesystem: $currentFs")
            if (sampleFilenames.isNotEmpty()) {
                appendLine("Sample filenames: ${sampleFilenames.take(15).joinToString(", ")}")
            }
        }

        val jsonStr = runWithFallback(primaryStructuredModel, fallbackStructuredModel) { model ->
            val buf = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buf.append(chunk.text.orEmpty())
            }
            buf.toString()
        }
        val obj = JSONObject(jsonStr)
        return DiscRecommendation(
            suggestedVolumeLabel = obj.getString("suggestedVolumeLabel"),
            recommendedPreset = obj.getString("recommendedPreset"),
            recommendedCapacity = obj.getString("recommendedCapacity"),
            reasoning = obj.getString("reasoning")
        )
    }

    suspend fun suggestQuickVolumeLabel(projectName: String, sampleNames: List<String>): String {
        val prompt = "Suggest a single clean uppercase optical disc volume label (max 16 chars, A-Z 0-9 _ only, no explanation) for project '$projectName' with files: ${sampleNames.take(6).joinToString(", ")}"
        val response = withTimeout(15_000L) {
            fastLiteModel.generateContent(prompt)
        }
        return response.text.orEmpty()
            .uppercase()
            .replace(Regex("[^A-Z0-9_]"), "_")
            .trim('_')
            .take(16)
            .ifEmpty { "DISCFORGE_DISC" }
    }
}
