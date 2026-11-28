/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.ccbluex.liquidbounce.features.music.playback

import javazoom.jl.decoder.Bitstream
import javazoom.jl.decoder.Decoder
import javazoom.jl.decoder.SampleBuffer
import net.ccbluex.liquidbounce.api.core.HttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.util.concurrent.locks.LockSupport
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.FloatControl
import javax.sound.sampled.SourceDataLine
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Streams an MP3 over HTTP, decodes it with JLayer and writes the PCM to a [SourceDataLine].
 *
 * Everything runs on a dedicated virtual thread: network, decoding and blocking audio writes never touch the
 * render thread. [play], [pause], [resume], [stop] and [positionMillis] may be called from any thread.
 */
@Suppress("TooManyFunctions")
class StreamingAudioBackend : AudioBackend {
    private val lock = Any()
    private var generation = 0L
    private var line: SourceDataLine? = null
    private var response: Response? = null
    private var paused = false
    private var volume = 1f
    private var sourceUrl: String? = null
    private var sourceListener: AudioBackend.Listener? = null

    /** Where the current stream starts counting from: 0 for a track, the seek target after a jump. */
    private var positionBaseMillis = 0L

    /** Smoothed RMS of the decoded PCM, written by the stream thread and read by the renderer. */
    @Volatile
    private var amplitudeBits: Int = 0

    override fun play(url: String, listener: AudioBackend.Listener) {
        val previous: SourceDataLine?
        val currentGeneration: Long
        synchronized(lock) {
            previous = releaseLocked()
            paused = false
            sourceUrl = url
            sourceListener = listener
            positionBaseMillis = 0L
            currentGeneration = generation
        }
        closeLine(previous)
        startStream(url, currentGeneration, listener, skipToMillis = 0L)
    }

    /**
     * Jumps to [millis] by starting the same stream over and decoding, but not playing, everything before the target.
     *
     * MP3 has no random access without an index, so the honest options are this or a byte-offset guess that lands on an
     * unknown frame. Skipping is done on the audio thread with the line closed, so the jump is silent and exact.
     */
    override fun seekTo(millis: Long): Boolean {
        val target = millis.coerceAtLeast(0L)
        val previous: SourceDataLine?
        val currentGeneration: Long
        val url: String
        val listener: AudioBackend.Listener
        synchronized(lock) {
            url = sourceUrl ?: return false
            listener = sourceListener ?: return false
            previous = restartLocked()
            positionBaseMillis = target
            currentGeneration = generation
        }
        closeLine(previous)
        startStream(url, currentGeneration, listener, skipToMillis = target)
        return true
    }

    private fun startStream(
        url: String,
        expectedGeneration: Long,
        listener: AudioBackend.Listener,
        skipToMillis: Long,
    ) {
        Thread.ofVirtual().name("LiquidBounce Music ", expectedGeneration).start {
            stream(url, expectedGeneration, listener, skipToMillis)
        }
    }

    override fun pause() {
        synchronized(lock) {
            paused = true
            line?.stop()
        }
    }

    override fun resume() {
        synchronized(lock) {
            paused = false
            line?.start()
        }
    }

    override fun stop() {
        val previous = synchronized(lock) { releaseLocked() }
        closeLine(previous)
    }

    override fun positionMillis(): Long = synchronized(lock) {
        val currentLine = line ?: return positionBaseMillis
        val sampleRate = currentLine.format.sampleRate
        if (sampleRate <= 0f) return positionBaseMillis
        positionBaseMillis + (currentLine.longFramePosition * 1_000.0 / sampleRate).toLong()
    }

    override fun setVolume(volume: Float) {
        synchronized(lock) {
            this.volume = volume.coerceIn(0f, 1f)
            applyVolume(line)
        }
    }

    private fun stream(
        url: String,
        expectedGeneration: Long,
        listener: AudioBackend.Listener,
        skipToMillis: Long,
    ) {
        var reachedEnd = false
        try {
            val request = Request.Builder().url(url).build()
            HttpClient.defaultClient.newCall(request).execute().use { currentResponse ->
                if (!claimResponse(currentResponse, expectedGeneration)) return
                if (!currentResponse.isSuccessful) {
                    listener.onError("Audio HTTP ${currentResponse.code}")
                    return
                }

                BufferedInputStream(currentResponse.body.byteStream()).use { input ->
                    val bitstream = Bitstream(input)
                    val decoder = Decoder()
                    reachedEnd = decode(decoder, bitstream, expectedGeneration, listener, skipToMillis)
                }
            }
            if (reachedEnd && isCurrent(expectedGeneration)) {
                listener.onFinished()
            }
        } catch (exception: InterruptedException) {
            // Stopped from another thread; the stream is no longer wanted and must not report an error.
        } catch (exception: Exception) {
            if (isCurrent(expectedGeneration)) {
                listener.onError(exception.message ?: exception.javaClass.simpleName)
            }
        } finally {
            val released = synchronized(lock) {
                if (isCurrent(expectedGeneration)) releaseLocked() else null
            }
            closeLine(released)
        }
    }

    /**
     * Puts the response of [expectedGeneration] into this backend, or closes it when the generation is stale.
     */
    private fun claimResponse(currentResponse: Response, expectedGeneration: Long): Boolean {
        val accepted = synchronized(lock) {
            if (!isCurrent(expectedGeneration)) {
                false
            } else {
                response = currentResponse
                true
            }
        }
        if (!accepted) {
            currentResponse.close()
        }
        return accepted
    }

    /**
     * @return whether the stream ended by reaching the last frame instead of being stopped or failing
     */
    private fun decode(
        decoder: Decoder,
        bitstream: Bitstream,
        expectedGeneration: Long,
        listener: AudioBackend.Listener,
        skipToMillis: Long,
    ): Boolean {
        var pcm = ByteArray(16_384)
        var announced = false
        var elapsedMillis = 0.0
        while (true) {
            if (!isCurrent(expectedGeneration)) return false
            if (!awaitPlayable(expectedGeneration)) return false
            val header = bitstream.readFrame() ?: return true
            val frame = decoder.decodeFrame(header, bitstream) as SampleBuffer
            val channels = decoder.outputChannels
            val sampleFrequency = frame.sampleFrequency
            val sampleCount = frame.bufferLength
            if (!announced && elapsedMillis < skipToMillis) {
                elapsedMillis += frameDurationMillis(sampleCount, channels, sampleFrequency)
                bitstream.closeFrame()
                continue
            }
            val currentLine = openLine(channels, sampleFrequency, expectedGeneration)
            if (!announced) {
                // A seek made while paused must not start the line; resume() starts it later.
                if (!paused) currentLine.start()
                announced = true
                listener.onStarted(null)
            }
            pcm = writeSamples(frame, currentLine, pcm)
            bitstream.closeFrame()
        }
    }

    /** Converts one decoded frame to little-endian 16-bit PCM, writes it to [line] and publishes its loudness. */
    private fun writeSamples(frame: SampleBuffer, line: SourceDataLine, pcm: ByteArray): ByteArray {
        val sampleCount = frame.bufferLength
        val byteCount = sampleCount * 2
        val buffer = if (pcm.size < byteCount) ByteArray(byteCount) else pcm
        var sumOfSquares = 0.0
        for (index in 0 until sampleCount) {
            val sample = frame.buffer[index].toInt()
            sumOfSquares += sample.toDouble() * sample
            buffer[index * 2] = sample.toByte()
            buffer[index * 2 + 1] = (sample ushr 8).toByte()
        }
        publishAmplitude(sumOfSquares, sampleCount)
        line.write(buffer, 0, byteCount)
        return buffer
    }

    /** Blocks this stream thread while paused; `false` means playback was stopped or replaced underneath it. */
    private fun awaitPlayable(expectedGeneration: Long): Boolean {
        while (paused) {
            if (!isCurrent(expectedGeneration)) return false
            LockSupport.parkNanos(10_000_000L)
        }
        return true
    }

    /** How much audio time one decoded frame covers, used to know when a seek has reached its target. */
    private fun frameDurationMillis(sampleCount: Int, channels: Int, sampleFrequency: Int): Double {
        if (channels <= 0 || sampleFrequency <= 0) return 0.0
        return sampleCount.toDouble() / channels * 1_000.0 / sampleFrequency
    }

    /**
     * Turns the RMS of one frame into a `0..1` value. Full scale is 16-bit PCM, and the square root of the mean
     * square is scaled up so ordinary music uses most of the range. The result follows a falling envelope, so the
     * visualiser decays smoothly instead of flickering.
     */
    private fun publishAmplitude(sumOfSquares: Double, sampleCount: Int) {
        if (sampleCount <= 0) return
        val rms = sqrt(sumOfSquares / sampleCount)
        val normalized = (rms / 32_768.0 * 3.0).coerceIn(0.0, 1.0).toFloat()
        val previous = Float.fromBits(amplitudeBits)
        val smoothed = if (normalized > previous) {
            previous + (normalized - previous) * 0.65f
        } else {
            previous * 0.82f
        }
        amplitudeBits = smoothed.coerceIn(0f, 1f).toBits()
    }

    override fun amplitude(): Float = Float.fromBits(amplitudeBits)

    private fun openLine(channels: Int, sampleRate: Int, expectedGeneration: Long): SourceDataLine {
        synchronized(lock) {
            line?.let { return it }
            if (!isCurrent(expectedGeneration)) throw InterruptedException("Playback stopped")
            val format = AudioFormat(sampleRate.toFloat(), 16, channels, true, false)
            val info = DataLine.Info(SourceDataLine::class.java, format, 64 * 1024)
            val created = AudioSystem.getLine(info) as SourceDataLine
            created.open(format, 64 * 1024)
            applyVolume(created)
            line = created
            return created
        }
    }

    private fun applyVolume(currentLine: SourceDataLine?) {
        if (currentLine == null || !currentLine.isControlSupported(FloatControl.Type.MASTER_GAIN)) return
        val control = currentLine.getControl(FloatControl.Type.MASTER_GAIN) as FloatControl
        val gain = if (volume == 0f) control.minimum else 20f * log10(volume)
        control.value = gain.coerceIn(control.minimum, control.maximum)
    }

    /**
     * Invalidates the current generation and detaches the line and response.
     *
     * @return the line this backend owned, to be closed by the caller outside [lock]
     */
    private fun releaseLocked(): SourceDataLine? {
        generation++
        paused = false
        response?.close()
        response = null
        return line.also { line = null }
    }

    /**
     * Invalidates the generation and detaches the line and response, keeping [paused] and the source so a seek can
     * restart the same track where the player left it.
     */
    private fun restartLocked(): SourceDataLine? {
        generation++
        response?.close()
        response = null
        return line.also { line = null }
    }

    private fun closeLine(target: SourceDataLine?) {
        if (target == null) return
        runCatching {
            target.stop()
            target.flush()
            target.close()
        }
    }

    private fun isCurrent(expectedGeneration: Long): Boolean = synchronized(lock) {
        generation == expectedGeneration
    }
}
