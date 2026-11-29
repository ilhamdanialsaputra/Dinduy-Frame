package app.dinduy.frame.model

import java.util.UUID

/** All time values in the model are microseconds (matches Media3 presentation time). */
typealias TimeUs = Long

const val US_PER_SECOND: TimeUs = 1_000_000L
const val US_PER_MS: TimeUs = 1_000L

/** Creates a new unique id for layers, keyframes, markers and other model objects. */
fun newId(): String = UUID.randomUUID().toString()

/** Converts a frame index to microseconds for the given frame rate. */
fun framesToUs(frames: Long, fps: Int): TimeUs = frames * US_PER_SECOND / fps

/** Floor conversion from microseconds to a frame index. */
fun usToFrame(timeUs: TimeUs, fps: Int): Long = Math.floorDiv(timeUs * fps, US_PER_SECOND)

/** Snaps a time to the nearest frame boundary. */
fun snapToFrame(timeUs: TimeUs, fps: Int): TimeUs {
    val frame = Math.floorDiv(timeUs * fps + US_PER_SECOND / 2, US_PER_SECOND)
    return framesToUs(frame, fps)
}

/** Duration of a single frame in microseconds (never zero). */
fun frameDurationUs(fps: Int): TimeUs = maxOf(1L, US_PER_SECOND / fps.coerceAtLeast(1))
