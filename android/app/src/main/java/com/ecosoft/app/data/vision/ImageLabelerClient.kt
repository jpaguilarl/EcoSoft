package com.ecosoft.app.data.vision

import android.content.Context
import android.net.Uri
import com.ecosoft.app.domain.model.DetectedLabel
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** On-device labeling contract (RF-03): pure list of labels, no Android types. */
interface ImageLabelerClient {
    /** @throws java.util.concurrent.TimeoutException when ML Kit exceeds the budget. */
    suspend fun label(filePath: String): List<DetectedLabel>
    fun close()
}

/**
 * ML Kit Image Labeling with the on-device base model (no network), confidences
 * ≥0.55, top 5. Failures are the caller's to swallow: the flow continues with
 * manual category selection.
 *
 * App-scoped on purpose: the model takes seconds to initialize the first time
 * after process start. Creating (and closing) a client per confirmation screen
 * cold-started the model on every report and exceeded the inference budget.
 * Screens must not close this instance.
 */
@Singleton
class MlKitImageLabelerClient @Inject constructor(
    @ApplicationContext private val context: Context,
) : ImageLabelerClient {

    private val labeler by lazy { ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS) }

    override suspend fun label(filePath: String): List<DetectedLabel> = withContext(Dispatchers.Default) {
        val file = File(filePath)
        if (!file.exists()) return@withContext emptyList()
        val image = InputImage.fromFilePath(context, Uri.fromFile(file))
        val labels = withTimeout(TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                labeler.process(image)
                    .addOnSuccessListener { detected ->
                        continuation.resume(
                            detected
                                .filter { it.confidence >= MIN_CONFIDENCE }
                                .sortedByDescending { it.confidence }
                                .take(MAX_LABELS)
                                .map { DetectedLabel(text = it.text, confidence = it.confidence) },
                        )
                    }
                    .addOnFailureListener { error ->
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                    .addOnCanceledListener {
                        if (continuation.isActive) {
                            continuation.cancel(CancellationException("ML Kit cancelled"))
                        }
                    }
            }
        }
        labels
    }

    override fun close() {
        runCatching { labeler.close() }
    }

    private companion object {
        const val TIMEOUT_MS = 3_000L
        const val MIN_CONFIDENCE = 0.55f
        const val MAX_LABELS = 5
    }
}
