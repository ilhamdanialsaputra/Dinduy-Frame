package app.dinduy.frame.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class AudioRole { MUSIC, VOICE_OVER, EXTRACTED, EFFECT }

/** Audio controls shared by video and audio layers. Volume is 0..2 (1 = original). */
@Serializable
data class AudioSettings(
    val volume: AnimatedProperty<Float> = constant(1f),
    val fadeInUs: TimeUs = 0L,
    val fadeOutUs: TimeUs = 0L,
    val muted: Boolean = false,
) {
    fun mapProperties(t: PropertyTransform) = copy(volume = t.apply(volume, FloatSpace))
}

/** What a layer actually is. Add a new layer type by adding a case here (and handling it in the engine). */
@Serializable
sealed interface LayerContent {
    @Serializable
    @SerialName("video")
    data class Video(
        val uri: String,
        val sourceDurationUs: TimeUs,
        val sourceWidth: Int,
        val sourceHeight: Int,
        val frameRate: Float = 30f,
        /** Display rotation metadata of the file (0, 90, 180, 270). Width/height are already rotated. */
        val rotationDeg: Int = 0,
        val hasAudio: Boolean = true,
        val audio: AudioSettings = AudioSettings(),
    ) : LayerContent

    @Serializable
    @SerialName("image")
    data class Image(val uri: String, val sourceWidth: Int, val sourceHeight: Int) : LayerContent

    /** GIF or other animated image. */
    @Serializable
    @SerialName("animated_image")
    data class AnimatedImage(
        val uri: String,
        val sourceDurationUs: TimeUs,
        val sourceWidth: Int,
        val sourceHeight: Int,
    ) : LayerContent

    @Serializable
    @SerialName("audio")
    data class Audio(
        val uri: String,
        val sourceDurationUs: TimeUs,
        val role: AudioRole = AudioRole.MUSIC,
        val audio: AudioSettings = AudioSettings(),
    ) : LayerContent

    @Serializable
    @SerialName("text")
    data class Text(val spec: TextSpec) : LayerContent

    @Serializable
    @SerialName("shape")
    data class Shape(val spec: ShapeSpec) : LayerContent

    /** Nested layers. Child times are relative to the group's start. */
    @Serializable
    @SerialName("group")
    data class Group(val children: List<Layer>) : LayerContent

    /** Applies the layer's [Layer.effects] to everything beneath it. */
    @Serializable
    @SerialName("adjustment")
    data object Adjustment : LayerContent

    /** Maps the properties of this content only (never recurses into group children). */
    fun mapProperties(t: PropertyTransform): LayerContent = when (this) {
        is Video -> copy(audio = audio.mapProperties(t))
        is Audio -> copy(audio = audio.mapProperties(t))
        is Text -> copy(spec = spec.mapProperties(t))
        is Shape -> copy(spec = spec.mapProperties(t))
        is Image, is AnimatedImage, is Group, Adjustment -> this
    }

    /** True if this content produces pixels. */
    val isVisual: Boolean get() = this !is Audio

    /** True if this content produces sound on its own. */
    val hasSound: Boolean get() = this is Audio || (this is Video && hasAudio)

    /** True if the content is backed by a media file with a fixed length. */
    val isMedia: Boolean get() = this is Video || this is Audio || this is AnimatedImage
}
