package com.revsic.app

/**
 * Local Demucs v4 bridge. All calls that decode, prepare or separate audio
 * must run on a worker thread. The model is downloaded separately and passed
 * as an app-private file path.
 *
 * Keep this API aligned with third_party/demucs-android/android/kotlin/NativeEngine.kt.
 */
internal object NativeEngine {
    fun interface ProgressListener {
        fun onProgress(fraction: Float, stage: String): Boolean
    }

    init { System.loadLibrary("sdengine_jni") }

    val sources = listOf("drums", "bass", "other", "vocals", "guitar", "piano")
    @Volatile private var loadedModelPath: String? = null

    @JvmStatic private external fun nativeLoadModel(path: String): String
    @JvmStatic private external fun nativePrepareInput(
        raw: String, sampleRate: Int, channels: Int, out: String, listener: ProgressListener?,
    ): String
    @JvmStatic private external fun nativeAnalyze(path: String): DoubleArray
    @JvmStatic private external fun nativeSeparate(
        prepared: String, outDir: String, write: BooleanArray, threads: Int, computeThreads: Int,
        gpu: Boolean, listener: ProgressListener?,
    ): DoubleArray
    @JvmStatic private external fun nativeComputeInfo(computeThreads: Int, gpu: Boolean): String
    @JvmStatic private external fun nativeCancel()

    @Synchronized fun loadModel(path: String) {
        if (loadedModelPath == path) return
        val error = nativeLoadModel(path)
        check(error.isEmpty()) { error }
        loadedModelPath = path
    }

    fun prepareInput(raw: String, sampleRate: Int, channels: Int, out: String,
                     listener: ProgressListener? = null) {
        val error = nativePrepareInput(raw, sampleRate, channels, out, listener)
        check(error.isEmpty()) { error }
    }

    fun separate(
        prepared: String, outputDirectory: String,
        selected: Set<String> = setOf("drums", "bass", "other", "vocals"),
        segmentThreads: Int = 1, computeThreads: Int = 0, useGpu: Boolean = true,
        listener: ProgressListener? = null,
    ): DoubleArray {
        require(selected.isNotEmpty() && selected.all { it in sources })
        val write = BooleanArray(sources.size) { sources[it] in selected }
        return nativeSeparate(prepared, outputDirectory, write, segmentThreads, computeThreads, useGpu, listener)
    }

    fun computeInfo(useGpu: Boolean = true, computeThreads: Int = 0): String =
        nativeComputeInfo(computeThreads, useGpu)

    fun cancel() = nativeCancel()
}
