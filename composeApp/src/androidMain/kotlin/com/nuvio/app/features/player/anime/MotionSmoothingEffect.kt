package com.nuvio.app.features.player.anime

import android.content.Context
import android.opengl.GLES20
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executor
import kotlin.math.floor
import kotlin.math.max

/**
 * Reports the frame rate the motion smoother interpolates to (0 when it passes frames through),
 * keeping only the latest program's word, like [AnimeShaderStatusTracker].
 */
internal class MotionSmoothingTracker(private val onChanged: (Int) -> Unit) {
    private var owner: Any? = null
    private var fps = 0

    @Synchronized
    fun publish(source: Any, fps: Int) {
        owner = source
        if (this.fps == fps) return
        this.fps = fps
        onChanged(fps)
    }

    @Synchronized
    fun clear(source: Any) {
        if (owner !== source) return
        owner = null
        if (fps == 0) return
        fps = 0
        onChanged(0)
    }
}

/**
 * Anime motion smoothing for ExoPlayer: adds motion-compensated in-between frames so playback
 * reaches [targetFps]. It runs after the Anime4K passes, on the frames they produce.
 */
@UnstableApi
internal class MotionSmoothingEffect(
    private val targetFps: Int,
    private val tracker: MotionSmoothingTracker? = null,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        MotionSmoothingProgram(targetFps = targetFps, useHdr = useHdr, tracker = tracker)

    companion object {
        /**
         * Timestamps of the frames to show for the source frame at [currentUs] after one at
         * [previousUs]: the points of a steady [targetFps] grid in (previousUs, currentUs], each
         * interpolated between the two. Empty when the source frame should be shown as it is:
         * the source already reaches [targetFps], or the gap is a stall or a jump rather than
         * a frame step.
         */
        fun outputTimestamps(previousUs: Long, currentUs: Long, targetFps: Int): List<Long> {
            val intervalUs = currentUs - previousUs
            if (intervalUs <= 0L || targetFps <= 0 || intervalUs > MAX_INTERPOLATED_INTERVAL_US) return emptyList()
            if (1_000_000f / intervalUs >= targetFps * MIN_GAIN) return emptyList()
            val periodUs = 1_000_000.0 / targetFps
            var index = floor(previousUs / periodUs).toLong() + 1
            val timestamps = ArrayList<Long>(MAX_FRAMES_PER_INTERVAL)
            while (timestamps.size < MAX_FRAMES_PER_INTERVAL) {
                val timestampUs = floor(index * periodUs).toLong()
                if (timestampUs > currentUs) break
                if (timestampUs > previousUs) timestamps += timestampUs
                index++
            }
            return timestamps
        }

        /** Gaps longer than this (under 10 FPS) are stalls, seeks or slideshows: never filled. */
        const val MAX_INTERPOLATED_INTERVAL_US = 100_000L
        /** Grid points in the longest filled gap at 60 FPS. */
        const val MAX_FRAMES_PER_INTERVAL = 6
        /** A grid point this close to the source frame shows the source frame itself. */
        const val SOURCE_FRAME_TOLERANCE_US = 500L
        /** Skip sources already within 10% of the target, such as 59.94 FPS for 60. */
        private const val MIN_GAIN = 0.9f
    }
}

@UnstableApi
private class MotionSmoothingProgram(
    private val targetFps: Int,
    private val useHdr: Boolean,
    private val tracker: MotionSmoothingTracker?,
) : GlShaderProgram {

    private class Program(val id: Int, val position: Int, val uniforms: Map<String, Int>) {
        fun uniform(name: String): Int = uniforms.getValue(name)
    }

    private class Pending(val presentationTimeUs: Long, val fraction: Float)

    private var inputListener: GlShaderProgram.InputListener = object : GlShaderProgram.InputListener {}
    private var outputListener: GlShaderProgram.OutputListener = object : GlShaderProgram.OutputListener {}
    private var errorListener: GlShaderProgram.ErrorListener = GlShaderProgram.ErrorListener { }
    private var errorExecutor: Executor = Executor { it.run() }

    private val quad: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(QUAD)
            position(0)
        }

    private var copyProgram: Program? = null
    private var lumaProgram: Program? = null
    private var motionProgram: Program? = null
    private var warpProgram: Program? = null
    private var interpolationDisabled = false

    private var width = 0
    private var height = 0
    private val freeOutputs = ArrayDeque<GlTextureInfo>()
    private val outputsInUse = mutableMapOf<Int, GlTextureInfo>()
    private var previousFrame: GlTextureInfo? = null
    private var previousLuma: GlTextureInfo? = null
    private var currentLuma: GlTextureInfo? = null
    private var motionField: GlTextureInfo? = null
    private var hasPrevious = false
    private var previousPresentationTimeUs = C.TIME_UNSET

    private var currentInput: GlTextureInfo? = null
    private var currentPresentationTimeUs = C.TIME_UNSET
    private val pending = ArrayDeque<Pending>()
    private var endOfStreamPending = false

    override fun setInputListener(inputListener: GlShaderProgram.InputListener) {
        this.inputListener = inputListener
        if (currentInput == null) inputListener.onReadyToAcceptInputFrame()
    }

    override fun setOutputListener(outputListener: GlShaderProgram.OutputListener) {
        this.outputListener = outputListener
    }

    override fun setErrorListener(executor: Executor, errorListener: GlShaderProgram.ErrorListener) {
        errorExecutor = executor
        this.errorListener = errorListener
    }

    override fun queueInputFrame(
        glObjectsProvider: GlObjectsProvider,
        inputTexture: GlTextureInfo,
        presentationTimeUs: Long,
    ) {
        try {
            ensureConfigured(inputTexture.width, inputTexture.height)
            currentInput = inputTexture
            currentPresentationTimeUs = presentationTimeUs
            val timestamps = if (!interpolationDisabled && hasPrevious) {
                MotionSmoothingEffect.outputTimestamps(previousPresentationTimeUs, presentationTimeUs, targetFps)
            } else {
                emptyList()
            }
            if (!interpolationDisabled) {
                try {
                    renderLuma(inputTexture)
                    if (timestamps.isNotEmpty()) renderMotionField()
                } catch (error: Exception) {
                    disableInterpolation(error)
                }
            }
            if (!interpolationDisabled && timestamps.isNotEmpty()) {
                tracker?.publish(this, targetFps)
                val intervalUs = (presentationTimeUs - previousPresentationTimeUs).toFloat()
                timestamps.forEach { timestampUs ->
                    val fraction = if (presentationTimeUs - timestampUs < MotionSmoothingEffect.SOURCE_FRAME_TOLERANCE_US) {
                        1f
                    } else {
                        (timestampUs - previousPresentationTimeUs) / intervalUs
                    }
                    pending += Pending(timestampUs, fraction)
                }
            } else {
                if (!interpolationDisabled && hasPrevious) tracker?.publish(this, 0)
                pending += Pending(presentationTimeUs, 1f)
            }
            drain()
        } catch (error: Exception) {
            reportError(error, presentationTimeUs)
        }
    }

    override fun releaseOutputFrame(outputTexture: GlTextureInfo) {
        val texture = outputsInUse.remove(outputTexture.texId) ?: return
        try {
            if (texture.width == width && texture.height == height) {
                freeOutputs.addLast(texture)
            } else {
                texture.release()
            }
            drain()
        } catch (error: Exception) {
            reportError(error, C.TIME_UNSET)
        }
    }

    override fun signalEndOfCurrentInputStream() {
        hasPrevious = false
        if (currentInput == null) {
            outputListener.onCurrentOutputStreamEnded()
        } else {
            endOfStreamPending = true
        }
    }

    override fun flush() {
        pending.clear()
        currentInput = null
        hasPrevious = false
        endOfStreamPending = false
        outputsInUse.values.forEach { texture ->
            if (texture.width == width && texture.height == height) freeOutputs.addLast(texture) else texture.release()
        }
        outputsInUse.clear()
        inputListener.onFlush()
        inputListener.onReadyToAcceptInputFrame()
    }

    override fun release() {
        tracker?.clear(this)
        try {
            releaseTextures()
            outputsInUse.values.forEach { it.release() }
            outputsInUse.clear()
            listOfNotNull(copyProgram, lumaProgram, motionProgram, warpProgram).forEach { GLES20.glDeleteProgram(it.id) }
            copyProgram = null
            lumaProgram = null
            motionProgram = null
            warpProgram = null
        } catch (error: GlUtil.GlException) {
            throw VideoFrameProcessingException(error)
        }
    }

    /** Emits the queued frames while output textures are free, then hands the input back. */
    private fun drain() {
        val input = currentInput ?: return
        while (pending.isNotEmpty()) {
            val output = freeOutputs.removeFirstOrNull() ?: if (outputsInUse.size + freeOutputs.size < OUTPUT_CAPACITY) {
                createTexture(width, height, useHdr)
            } else {
                return
            }
            val frame = pending.removeFirst()
            val interpolated = frame.fraction < 1f && !interpolationDisabled && try {
                renderInterpolated(output, input, frame.fraction)
                true
            } catch (error: Exception) {
                disableInterpolation(error)
                false
            }
            if (!interpolated) {
                if (frame.fraction < 1f) {
                    freeOutputs.addFirst(output)
                    continue
                }
                renderCopy(output, input)
            }
            outputsInUse[output.texId] = output
            outputListener.onOutputFrameAvailable(output, frame.presentationTimeUs)
            // The listener can release a frame right away, which drains (and may finish) this
            // input in a nested call.
            if (currentInput !== input) return
        }
        finishInput(input)
    }

    private fun finishInput(input: GlTextureInfo) {
        if (!interpolationDisabled) {
            try {
                renderCopy(checkNotNull(previousFrame), input)
                val luma = previousLuma
                previousLuma = currentLuma
                currentLuma = luma
                hasPrevious = !endOfStreamPending
                previousPresentationTimeUs = currentPresentationTimeUs
            } catch (error: Exception) {
                disableInterpolation(error)
            }
        }
        currentInput = null
        inputListener.onInputFrameProcessed(input)
        if (endOfStreamPending) {
            endOfStreamPending = false
            hasPrevious = false
            outputListener.onCurrentOutputStreamEnded()
        }
        inputListener.onReadyToAcceptInputFrame()
    }

    private fun ensureConfigured(inputWidth: Int, inputHeight: Int) {
        if (copyProgram == null) {
            copyProgram = compile(COPY_FRAGMENT_SHADER, listOf("uTexture"))
        }
        if (inputWidth == width && inputHeight == height) return
        releaseTextures()
        width = inputWidth
        height = inputHeight
        hasPrevious = false
        if (interpolationDisabled) return
        try {
            if (lumaProgram == null) lumaProgram = compile(LUMA_FRAGMENT_SHADER, listOf("uTexture", "uTexel"))
            if (motionProgram == null) {
                motionProgram = compile(MOTION_FRAGMENT_SHADER, listOf("uPrevious", "uCurrent", "uLumaTexel"))
            }
            if (warpProgram == null) {
                warpProgram = compile(
                    WARP_FRAGMENT_SHADER,
                    listOf("uPrevious", "uCurrent", "uMotion", "uFraction", "uLumaTexel"),
                )
            }
            val lumaWidth = max(1, (width + LUMA_SCALE - 1) / LUMA_SCALE)
            val lumaHeight = max(1, (height + LUMA_SCALE - 1) / LUMA_SCALE)
            previousFrame = createTexture(width, height, useHdr)
            previousLuma = createTexture(lumaWidth, lumaHeight, false)
            currentLuma = createTexture(lumaWidth, lumaHeight, false)
            motionField = createTexture(
                max(1, (lumaWidth + MOTION_BLOCK - 1) / MOTION_BLOCK),
                max(1, (lumaHeight + MOTION_BLOCK - 1) / MOTION_BLOCK),
                false,
            )
        } catch (error: Exception) {
            disableInterpolation(error)
        }
    }

    private fun disableInterpolation(error: Exception) {
        Log.w(TAG, "Motion smoothing failed, passing frames through", error)
        interpolationDisabled = true
        hasPrevious = false
        val queued = pending.isNotEmpty()
        pending.removeAll { it.fraction < 1f }
        if (queued && pending.isEmpty() && currentInput != null) {
            pending += Pending(currentPresentationTimeUs, 1f)
        }
        tracker?.publish(this, 0)
        runCatching {
            listOfNotNull(previousFrame, previousLuma, currentLuma, motionField).forEach { it.release() }
        }
        previousFrame = null
        previousLuma = null
        currentLuma = null
        motionField = null
    }

    private fun releaseTextures() {
        freeOutputs.forEach { it.release() }
        freeOutputs.clear()
        listOfNotNull(previousFrame, previousLuma, currentLuma, motionField).forEach { it.release() }
        previousFrame = null
        previousLuma = null
        currentLuma = null
        motionField = null
    }

    private fun renderCopy(target: GlTextureInfo, source: GlTextureInfo) {
        val program = checkNotNull(copyProgram)
        begin(program, target)
        bindTexture(program.uniform("uTexture"), 0, source.texId)
        drawQuad(program)
    }

    private fun renderLuma(source: GlTextureInfo) {
        val program = checkNotNull(lumaProgram)
        val target = checkNotNull(currentLuma)
        begin(program, target)
        bindTexture(program.uniform("uTexture"), 0, source.texId)
        GLES20.glUniform2f(program.uniform("uTexel"), 1f / source.width, 1f / source.height)
        drawQuad(program)
    }

    private fun renderMotionField() {
        val program = checkNotNull(motionProgram)
        val luma = checkNotNull(currentLuma)
        begin(program, checkNotNull(motionField))
        bindTexture(program.uniform("uPrevious"), 0, checkNotNull(previousLuma).texId)
        bindTexture(program.uniform("uCurrent"), 1, luma.texId)
        GLES20.glUniform2f(program.uniform("uLumaTexel"), 1f / luma.width, 1f / luma.height)
        drawQuad(program)
    }

    private fun renderInterpolated(target: GlTextureInfo, current: GlTextureInfo, fraction: Float) {
        val program = checkNotNull(warpProgram)
        val luma = checkNotNull(currentLuma)
        begin(program, target)
        bindTexture(program.uniform("uPrevious"), 0, checkNotNull(previousFrame).texId)
        bindTexture(program.uniform("uCurrent"), 1, current.texId)
        bindTexture(program.uniform("uMotion"), 2, checkNotNull(motionField).texId)
        GLES20.glUniform1f(program.uniform("uFraction"), fraction)
        GLES20.glUniform2f(program.uniform("uLumaTexel"), 1f / luma.width, 1f / luma.height)
        drawQuad(program)
    }

    private fun begin(program: Program, target: GlTextureInfo) {
        GlUtil.focusFramebufferUsingCurrentContext(target.fboId, target.width, target.height)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUseProgram(program.id)
    }

    private fun bindTexture(location: Int, unit: Int, texId: Int) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glUniform1i(location, unit)
    }

    private fun drawQuad(program: Program) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        quad.position(0)
        GLES20.glEnableVertexAttribArray(program.position)
        GLES20.glVertexAttribPointer(program.position, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(program.position)
        GlUtil.checkGlError()
    }

    private fun createTexture(textureWidth: Int, textureHeight: Int, highPrecision: Boolean): GlTextureInfo {
        val texId = GlUtil.createTexture(textureWidth, textureHeight, highPrecision)
        val fboId = GlUtil.createFboForTexture(texId)
        return GlTextureInfo(texId, fboId, C.INDEX_UNSET, textureWidth, textureHeight)
    }

    private fun compile(fragmentSource: String, uniforms: List<String>): Program {
        val vertex = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fragment = try {
            compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        } catch (error: Exception) {
            GLES20.glDeleteShader(vertex)
            throw error
        }
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertex)
        GLES20.glAttachShader(program, fragment)
        GLES20.glLinkProgram(program)
        GLES20.glDeleteShader(vertex)
        GLES20.glDeleteShader(fragment)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] != GLES20.GL_TRUE) {
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            throw IllegalStateException("Motion smoothing shader link failed: $log")
        }
        return Program(
            id = program,
            position = GLES20.glGetAttribLocation(program, "aPosition"),
            uniforms = uniforms.associateWith { GLES20.glGetUniformLocation(program, it) },
        )
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] != GLES20.GL_TRUE) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("Motion smoothing shader compile failed: $log")
        }
        return shader
    }

    private fun reportError(error: Exception, presentationTimeUs: Long) {
        val exception = error as? VideoFrameProcessingException
            ?: VideoFrameProcessingException(error, presentationTimeUs)
        errorExecutor.execute { errorListener.onError(exception) }
    }

    private companion object {
        const val TAG = "MotionSmoothingEffect"
        /** Room for every frame of one source frame's gap, plus one still held downstream. */
        const val OUTPUT_CAPACITY = MotionSmoothingEffect.MAX_FRAMES_PER_INTERVAL + 1
        /** Motion is searched on a luma copy at 1/4 of the frame size... */
        const val LUMA_SCALE = 4
        /** ...with one vector per 4x4 luma block (16x16 frame pixels). */
        const val MOTION_BLOCK = 4

        val QUAD = floatArrayOf(
            -1f, -1f,
            1f, -1f,
            -1f, 1f,
            1f, 1f,
        )

        const val PRECISION = "#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
            "precision highp float;\n" +
            "#else\n" +
            "precision mediump float;\n" +
            "#endif\n"

        const val VERTEX_SHADER = "attribute vec2 aPosition;\n" +
            "varying vec2 vTexCoord;\n" +
            "void main() {\n" +
            "    vTexCoord = aPosition * 0.5 + 0.5;\n" +
            "    gl_Position = vec4(aPosition, 0.0, 1.0);\n" +
            "}\n"

        const val COPY_FRAGMENT_SHADER = PRECISION +
            "varying vec2 vTexCoord;\n" +
            "uniform sampler2D uTexture;\n" +
            "void main() {\n" +
            "    gl_FragColor = texture2D(uTexture, vTexCoord);\n" +
            "}\n"

        /** A 4x4 box average of the frame's luma, from four bilinear taps. */
        const val LUMA_FRAGMENT_SHADER = PRECISION +
            "varying vec2 vTexCoord;\n" +
            "uniform sampler2D uTexture;\n" +
            "uniform vec2 uTexel;\n" +
            "const vec3 LUMA = vec3(0.299, 0.587, 0.114);\n" +
            "void main() {\n" +
            "    vec3 c = texture2D(uTexture, vTexCoord + uTexel * vec2(-1.0, -1.0)).rgb\n" +
            "        + texture2D(uTexture, vTexCoord + uTexel * vec2(1.0, -1.0)).rgb\n" +
            "        + texture2D(uTexture, vTexCoord + uTexel * vec2(-1.0, 1.0)).rgb\n" +
            "        + texture2D(uTexture, vTexCoord + uTexel * vec2(1.0, 1.0)).rgb;\n" +
            "    gl_FragColor = vec4(vec3(dot(c * 0.25, LUMA)), 1.0);\n" +
            "}\n"

        /**
         * Block matching: for each 4x4 luma block, the displacement within ±8 luma texels
         * (±32 frame pixels) whose 3x3 patch best matches the next frame, with a small bias
         * toward no motion so flat areas stay put. The vector is stored in rg around 0.5 and
         * the match error in b.
         */
        const val MOTION_FRAGMENT_SHADER = PRECISION +
            "varying vec2 vTexCoord;\n" +
            "uniform sampler2D uPrevious;\n" +
            "uniform sampler2D uCurrent;\n" +
            "uniform vec2 uLumaTexel;\n" +
            "const float RANGE = 8.0;\n" +
            "float patchCost(vec2 d) {\n" +
            "    float cost = 0.0;\n" +
            "    for (int y = -1; y <= 1; y++) {\n" +
            "        for (int x = -1; x <= 1; x++) {\n" +
            "            vec2 p = vTexCoord + vec2(float(x), float(y)) * 2.0 * uLumaTexel;\n" +
            "            cost += abs(texture2D(uPrevious, p).r - texture2D(uCurrent, p + d * uLumaTexel).r);\n" +
            "        }\n" +
            "    }\n" +
            "    return cost / 9.0;\n" +
            "}\n" +
            "void main() {\n" +
            "    vec2 best = vec2(0.0);\n" +
            "    float bestCost = patchCost(best);\n" +
            "    for (int y = -8; y <= 8; y++) {\n" +
            "        for (int x = -8; x <= 8; x++) {\n" +
            "            vec2 d = vec2(float(x), float(y));\n" +
            "            float cost = patchCost(d) + 0.0015 * length(d);\n" +
            "            if (cost < bestCost) {\n" +
            "                bestCost = cost;\n" +
            "                best = d;\n" +
            "            }\n" +
            "        }\n" +
            "    }\n" +
            "    gl_FragColor = vec4(best / (4.0 * RANGE) + 0.5, clamp(bestCost * 4.0, 0.0, 1.0), 1.0);\n" +
            "}\n"

        /**
         * Warps the previous frame forward and the next frame back along the motion field and
         * blends them. Where the two warped samples disagree (occlusions, scene cuts, motion the
         * search could not follow) it shows the nearer source frame instead of a smeared blend.
         */
        const val WARP_FRAGMENT_SHADER = PRECISION +
            "varying vec2 vTexCoord;\n" +
            "uniform sampler2D uPrevious;\n" +
            "uniform sampler2D uCurrent;\n" +
            "uniform sampler2D uMotion;\n" +
            "uniform float uFraction;\n" +
            "uniform vec2 uLumaTexel;\n" +
            "const float RANGE = 8.0;\n" +
            "void main() {\n" +
            "    vec4 m = texture2D(uMotion, vTexCoord);\n" +
            "    vec2 d = (m.rg - 0.5) * 4.0 * RANGE * uLumaTexel;\n" +
            "    vec4 a = texture2D(uPrevious, vTexCoord - uFraction * d);\n" +
            "    vec4 b = texture2D(uCurrent, vTexCoord + (1.0 - uFraction) * d);\n" +
            "    float error = dot(abs(a.rgb - b.rgb), vec3(0.3333));\n" +
            "    vec4 nearest = uFraction < 0.5 ? texture2D(uPrevious, vTexCoord) : texture2D(uCurrent, vTexCoord);\n" +
            "    float fallback = max(smoothstep(0.05, 0.14, error), smoothstep(0.35, 0.6, m.b));\n" +
            "    gl_FragColor = vec4(mix(mix(a, b, uFraction), nearest, fallback).rgb, 1.0);\n" +
            "}\n"
    }
}
