package com.nade.komvid

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.EncoderSelector
import androidx.media3.transformer.EncoderUtil
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume

sealed interface TranscodeResult {
    data class Success(val savedUri: Uri, val finalSizeBytes: Long) : TranscodeResult
    data class Failure(val errorMessage: String) : TranscodeResult
}

class VideoTranscoder(private val context: Context) {

    private fun setExportBreadcrumb(inProgress: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_EXPORT_IN_PROGRESS, inProgress)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "komvid_export_state"
        private const val KEY_EXPORT_IN_PROGRESS = "export_in_progress"
    }

    /**
     * Runs the export with a fallback chain (see [fallbackAttempts]): if the
     * requested codec's encoder rejects the job, the other codec is tried,
     * then both again without the GL Presentation effect. A failure only
     * surfaces as an error screen after every attempt fails; it must never
     * force-close. Note: Media3 1.3.1's public API cannot force a software
     * encoder or cap the encoder operating-rate; DefaultEncoderFactory's
     * built-in fallback is enabled explicitly instead.
     */
    suspend fun startTranscode(
        videoUri: Uri,
        mimeType: String,
        targetBitrateBps: Int,
        outputSize: OutputSize,
        sourceWidth: Int,
        sourceHeight: Int,
        frameRateCap: Int = 0,
        muteAudio: Boolean = false,
        trimStartMs: Long = -1L,
        trimEndMs: Long = -1L,
        onProgress: (Int, String) -> Unit
    ): TranscodeResult {
        val needsPresentation = !isSameSize(outputSize, sourceWidth, sourceHeight)
        // Breadcrumb: if a previous export set the flag and never cleared
        // it, the process died natively mid-export (retry loop cannot run
        // after SIGSEGV). Go straight to software H.264 safe mode.
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val previousExportDied = prefs.getBoolean(KEY_EXPORT_IN_PROGRESS, false)
        val attempts = if (previousExportDied) {
            safeModeAttempts(needsPresentation)
        } else {
            fallbackAttempts(mimeType, needsPresentation)
        }
        var lastFailure: TranscodeResult.Failure? = null
        for ((index, attempt) in attempts.withIndex()) {
            if (index > 0) onProgress(0, "--:--")
            val result = runAttempt(
                videoUri = videoUri,
                attempt = attempt,
                targetBitrateBps = adjustedBitrateBps(targetBitrateBps, mimeType, attempt.mimeType),
                outputSize = outputSize,
                frameRateCap = frameRateCap,
                muteAudio = muteAudio,
                trimStartMs = trimStartMs,
                trimEndMs = trimEndMs,
                onProgress = onProgress
            )
            if (result is TranscodeResult.Success) return result
            lastFailure = result as TranscodeResult.Failure
            // A gallery-save failure is not an encoder problem; retrying the
            // whole transcode would not help.
            if (lastFailure.errorMessage.startsWith("MediaStoreError")) return lastFailure
        }
        return lastFailure ?: TranscodeResult.Failure("Hardware encoder gagal memproses video.")
    }

    @OptIn(UnstableApi::class)
    private suspend fun runAttempt(
        videoUri: Uri,
        attempt: TranscodeAttempt,
        targetBitrateBps: Int,
        outputSize: OutputSize,
        frameRateCap: Int,
        muteAudio: Boolean,
        trimStartMs: Long,
        trimEndMs: Long,
        onProgress: (Int, String) -> Unit
    ): TranscodeResult = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { continuation ->
            val tempFile = File(context.cacheDir, "temp_komvid_${System.currentTimeMillis()}.mp4")
            var progressJob: Job? = null
            var transformer: Transformer? = null

            fun resumeOnce(result: TranscodeResult) {
                progressJob?.cancel()
                if (continuation.isActive) continuation.resume(result)
            }

            try {
                val videoEncoderSettings = VideoEncoderSettings.Builder()
                    .setBitrate(targetBitrateBps)
                    .build()

                val encoderFactoryBuilder = DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(videoEncoderSettings)
                    .setEnableFallback(true)
                if (attempt.forceSoftware) {
                    // Default selector filters software encoders out; query
                    // all encoders and keep only non-hardware ones.
                    encoderFactoryBuilder.setVideoEncoderSelector(
                        EncoderSelector { mime ->
                            val all = EncoderUtil.getSupportedEncoders(mime)
                            val software = all.filter {
                                !EncoderUtil.isHardwareAccelerated(it, mime)
                            }
                            ImmutableList.copyOf(software.ifEmpty { all })
                        }
                    )
                }
                val encoderFactory = encoderFactoryBuilder.build()

                val transformerBuilder = Transformer.Builder(context)
                    .setVideoMimeType(attempt.mimeType)
                if (attempt.forceAacAudio && !muteAudio) {
                    transformerBuilder.setAudioMimeType(MimeTypes.AUDIO_AAC)
                }
                val builtTransformer = transformerBuilder
                    .setEncoderFactory(encoderFactory)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            setExportBreadcrumb(false)
                            progressJob?.cancel()
                            val finalSize = tempFile.length()
                            // Gallery copy can be hundreds of MB: never on main thread.
                            CoroutineScope(Dispatchers.IO).launch {
                                val savedUri = try {
                                    saveToPublicGallery(tempFile, "Komvid_${System.currentTimeMillis()}.mp4")
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Throwable) {
                                    null
                                }
                                tempFile.delete()
                                withContext(Dispatchers.Main) {
                                    if (savedUri != null) {
                                        resumeOnce(TranscodeResult.Success(savedUri, finalSize))
                                    } else {
                                        resumeOnce(
                                            TranscodeResult.Failure(
                                                "MediaStoreError: Gagal menyimpan hasil kompresi ke folder Movies/Komvid. Pastikan ruang penyimpanan internal mencukupi."
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            setExportBreadcrumb(false)
                            tempFile.delete()
                            exportException.printStackTrace()
                            val causeMsg = exportException.cause?.localizedMessage
                                ?: exportException.localizedMessage
                                ?: "Hardware encoder gagal memproses video."
                            val errorText = "ExportException (${exportException.errorCode}): ${exportException.getErrorCodeName()} — $causeMsg"
                            resumeOnce(TranscodeResult.Failure(errorText))
                        }
                    })
                    .build()
                transformer = builtTransformer

                val mediaItemBuilder = MediaItem.Builder().setUri(videoUri)
                if (trimStartMs >= 0L && trimEndMs > trimStartMs) {
                    val clippingConfig = MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(trimStartMs)
                        .setEndPositionMs(trimEndMs)
                        .build()
                    mediaItemBuilder.setClippingConfiguration(clippingConfig)
                }
                val mediaItem = mediaItemBuilder.build()

                val editedMediaItemBuilder = EditedMediaItem.Builder(mediaItem)
                    .setRemoveAudio(muteAudio)
                val videoEffects = mutableListOf<androidx.media3.common.Effect>()
                if (attempt.usePresentation) {
                    videoEffects += Presentation.createForWidthAndHeight(
                        outputSize.width,
                        outputSize.height,
                        Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                    )
                }
                if (frameRateCap > 0) {
                    // VideoEncoderSettings has no frame-rate control in
                    // Media3 1.3.1; drop frames in the GL pipeline instead.
                    // Only set when source fps exceeds the cap.
                    videoEffects += FrameDropEffect.createDefaultFrameDropEffect(
                        frameRateCap.toFloat()
                    )
                }
                if (videoEffects.isNotEmpty()) {
                    editedMediaItemBuilder.setEffects(Effects(emptyList(), videoEffects))
                }
                val editedMediaItem = editedMediaItemBuilder.build()

                setExportBreadcrumb(true)
                builtTransformer.start(editedMediaItem, tempFile.absolutePath)

                val startTime = System.currentTimeMillis()
                progressJob = launch {
                    val progressHolder = ProgressHolder()
                    while (isActive) {
                        val progressState = try {
                            builtTransformer.getProgress(progressHolder)
                        } catch (_: Throwable) {
                            Transformer.PROGRESS_STATE_NOT_STARTED
                        }
                        if (progressState == Transformer.PROGRESS_STATE_AVAILABLE) {
                            val p = progressHolder.progress.coerceIn(0, 100)
                            if (p > 0) {
                                val elapsedSec = (System.currentTimeMillis() - startTime) / 1000L
                                val totalEstSec = (elapsedSec * 100L) / p
                                val remainSec = (totalEstSec - elapsedSec).coerceAtLeast(0L)
                                val mins = remainSec / 60L
                                val secs = remainSec % 60L
                                val etaStr = String.format(Locale.US, "%02d:%02d", mins, secs)
                                onProgress(p, etaStr)
                            } else {
                                onProgress(0, "--:--")
                            }
                        }
                        delay(800)
                    }
                }
            } catch (e: CancellationException) {
                setExportBreadcrumb(false)
                tempFile.delete()
                throw e
            } catch (e: Throwable) {
                setExportBreadcrumb(false)
                // Encoder configure/start can throw (or Error) on some ROMs;
                // convert to a retryable failure instead of force-closing.
                tempFile.delete()
                e.printStackTrace()
                resumeOnce(
                    TranscodeResult.Failure(
                        "${e.javaClass.simpleName}: ${e.localizedMessage ?: "Hardware encoder gagal memproses video."}"
                    )
                )
            }

            continuation.invokeOnCancellation {
                progressJob?.cancel()
                val cancelAction = {
                    runCatching { transformer?.cancel() }
                    tempFile.delete()
                    Unit
                }
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    cancelAction()
                } else {
                    Handler(Looper.getMainLooper()).post { cancelAction() }
                }
            }
        }
    }

    private fun saveToPublicGallery(tempFile: File, fileName: String): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Komvid")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Komvid")
                if (!dir.exists()) dir.mkdirs()
                put(MediaStore.Video.Media.DATA, File(dir, fileName).absolutePath)
            }
        }

        var uri: Uri? = null
        var committed = false
        try {
            // insert() inside the try: some ROMs throw here instead of
            // returning null, which used to crash the app at save time.
            uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            val targetUri = uri
            resolver.openOutputStream(targetUri).use { outStream ->
                if (outStream == null) throw IllegalStateException("Output stream null")
                tempFile.inputStream().use { inStream ->
                    inStream.copyTo(outStream)
                }
            }
            committed = true
            targetUri
        } catch (e: Throwable) {
            e.printStackTrace()
            null
        } finally {
            val finalUri = uri
            if (finalUri != null) {
                if (committed) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val clearPending = ContentValues().apply {
                            put(MediaStore.Video.Media.IS_PENDING, 0)
                        }
                        runCatching { resolver.update(finalUri, clearPending, null, null) }
                    }
                } else {
                    // Never leave a pending/empty gallery row behind.
                    runCatching { resolver.delete(finalUri, null, null) }
                }
            }
        }
        return if (committed) uri else null
    }
}
