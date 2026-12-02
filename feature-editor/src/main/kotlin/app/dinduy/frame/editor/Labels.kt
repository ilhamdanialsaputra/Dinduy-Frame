package app.dinduy.frame.editor

import androidx.annotation.StringRes
import app.dinduy.frame.model.BlendMode
import app.dinduy.frame.model.CanvasPreset
import app.dinduy.frame.model.EffectKind
import app.dinduy.frame.model.TransitionKind
import app.dinduy.frame.model.MotionStyle
import app.dinduy.frame.model.QuickAnimation
import app.dinduy.frame.model.ShapeKind
import app.dinduy.frame.ui.R as UiR

/** Maps model enums to English display strings (all text lives in strings.xml). */
@StringRes fun blendLabel(m: BlendMode): Int = when (m) {
    BlendMode.NORMAL -> UiR.string.blend_normal; BlendMode.DARKEN -> UiR.string.blend_darken; BlendMode.MULTIPLY -> UiR.string.blend_multiply
    BlendMode.COLOR_BURN -> UiR.string.blend_color_burn; BlendMode.LIGHTEN -> UiR.string.blend_lighten; BlendMode.SCREEN -> UiR.string.blend_screen
    BlendMode.COLOR_DODGE -> UiR.string.blend_color_dodge; BlendMode.ADD -> UiR.string.blend_add; BlendMode.OVERLAY -> UiR.string.blend_overlay
    BlendMode.SOFT_LIGHT -> UiR.string.blend_soft_light; BlendMode.HARD_LIGHT -> UiR.string.blend_hard_light; BlendMode.DIFFERENCE -> UiR.string.blend_difference
    BlendMode.EXCLUSION -> UiR.string.blend_exclusion; BlendMode.HUE -> UiR.string.blend_hue; BlendMode.SATURATION -> UiR.string.blend_saturation
    BlendMode.COLOR -> UiR.string.blend_color; BlendMode.LUMINOSITY -> UiR.string.blend_luminosity
}

@StringRes fun effectLabel(k: EffectKind): Int = when (k) {
    EffectKind.BRIGHTNESS -> UiR.string.fx_brightness; EffectKind.CONTRAST -> UiR.string.fx_contrast; EffectKind.SATURATION -> UiR.string.fx_saturation
    EffectKind.HUE -> UiR.string.fx_hue; EffectKind.BLUR -> UiR.string.fx_blur; EffectKind.VIGNETTE -> UiR.string.fx_vignette
    EffectKind.GRAYSCALE -> UiR.string.fx_grayscale; EffectKind.OPACITY_BOOST -> UiR.string.fx_fade
    EffectKind.FILTER_VIVID -> UiR.string.fx_filter_vivid; EffectKind.FILTER_CINEMA -> UiR.string.fx_filter_cinema
    EffectKind.FILTER_WARM -> UiR.string.fx_filter_warm; EffectKind.FILTER_COOL -> UiR.string.fx_filter_cool
    EffectKind.FILTER_FADED -> UiR.string.fx_filter_faded; EffectKind.FILTER_NOIR -> UiR.string.fx_filter_noir
    EffectKind.FILTER_SEPIA -> UiR.string.fx_filter_sepia; EffectKind.FILTER_SUNSET -> UiR.string.fx_filter_sunset
    EffectKind.FILTER_MINT -> UiR.string.fx_filter_mint; EffectKind.FILTER_RETRO -> UiR.string.fx_filter_retro
    EffectKind.FILTER_DREAM -> UiR.string.fx_filter_dream; EffectKind.FILTER_PUNCH -> UiR.string.fx_filter_punch
}

@StringRes fun transitionLabel(k: TransitionKind): Int = when (k) {
    TransitionKind.FADE -> UiR.string.tr_fade; TransitionKind.DIP_TO_BLACK -> UiR.string.tr_dip_to_black
    TransitionKind.WIPE_LEFT -> UiR.string.tr_wipe_left; TransitionKind.WIPE_RIGHT -> UiR.string.tr_wipe_right
    TransitionKind.SLIDE_UP -> UiR.string.tr_slide_up; TransitionKind.SLIDE_DOWN -> UiR.string.tr_slide_down
    TransitionKind.DIRECTIONAL_WIPE -> UiR.string.tr_directional_wipe; TransitionKind.CROSSWARP -> UiR.string.tr_crosswarp
    TransitionKind.CIRCLE_OPEN -> UiR.string.tr_circle_open; TransitionKind.RADIAL -> UiR.string.tr_radial
    TransitionKind.SIMPLE_ZOOM -> UiR.string.tr_simple_zoom; TransitionKind.CROSS_ZOOM -> UiR.string.tr_cross_zoom
    TransitionKind.DREAMY -> UiR.string.tr_dreamy; TransitionKind.RIPPLE -> UiR.string.tr_ripple
    TransitionKind.PIXELIZE -> UiR.string.tr_pixelize; TransitionKind.POLKA_DOTS -> UiR.string.tr_polka_dots
    TransitionKind.LINEAR_BLUR -> UiR.string.tr_linear_blur; TransitionKind.GLITCH -> UiR.string.tr_glitch
}

/** Slider range, default and display scale for an effect. */
fun effectRange(k: EffectKind): ClosedFloatingPointRange<Float> = when (k) {
    EffectKind.BRIGHTNESS, EffectKind.CONTRAST, EffectKind.SATURATION, EffectKind.OPACITY_BOOST -> -1f..1f
    EffectKind.HUE -> -180f..180f
    EffectKind.BLUR -> 0f..60f
    EffectKind.VIGNETTE, EffectKind.GRAYSCALE -> 0f..1f
    else -> 0f..1f // filter preset: intensitas
}

fun effectDefault(k: EffectKind): Float = when (k) {
    EffectKind.BLUR -> 12f
    EffectKind.VIGNETTE -> 0.5f
    EffectKind.GRAYSCALE -> 1f
    EffectKind.HUE -> 30f
    EffectKind.BRIGHTNESS, EffectKind.CONTRAST, EffectKind.SATURATION, EffectKind.OPACITY_BOOST -> 0.2f
    else -> 1f
}

@StringRes fun shapeLabel(k: ShapeKind): Int = when (k) {
    ShapeKind.RECTANGLE -> UiR.string.shape_rectangle; ShapeKind.ROUNDED_RECTANGLE -> UiR.string.shape_rounded; ShapeKind.CIRCLE -> UiR.string.shape_circle
    ShapeKind.TRIANGLE -> UiR.string.shape_triangle; ShapeKind.STAR -> UiR.string.shape_star; ShapeKind.POLYGON -> UiR.string.shape_polygon
    ShapeKind.LINE -> UiR.string.shape_line; ShapeKind.ARROW -> UiR.string.shape_arrow
}

@StringRes fun presetLabel(p: CanvasPreset): Int = when (p) {
    CanvasPreset.PORTRAIT_9_16 -> UiR.string.preset_9_16; CanvasPreset.SQUARE_1_1 -> UiR.string.preset_1_1; CanvasPreset.LANDSCAPE_16_9 -> UiR.string.preset_16_9
    CanvasPreset.PORTRAIT_4_5 -> UiR.string.preset_4_5; CanvasPreset.LANDSCAPE_4_3 -> UiR.string.preset_4_3; CanvasPreset.PORTRAIT_3_4 -> UiR.string.preset_3_4
    CanvasPreset.CINEMA_21_9 -> UiR.string.preset_21_9
}

@StringRes fun quickLabel(a: QuickAnimation): Int = when (a) {
    QuickAnimation.FADE_IN -> UiR.string.qa_fade_in; QuickAnimation.FADE_OUT -> UiR.string.qa_fade_out
    QuickAnimation.SLIDE_IN_LEFT -> UiR.string.qa_slide_in_left; QuickAnimation.SLIDE_IN_RIGHT -> UiR.string.qa_slide_in_right
    QuickAnimation.SLIDE_IN_UP -> UiR.string.qa_slide_in_up; QuickAnimation.SLIDE_IN_DOWN -> UiR.string.qa_slide_in_down
    QuickAnimation.SLIDE_OUT_LEFT -> UiR.string.qa_slide_out_left; QuickAnimation.SLIDE_OUT_RIGHT -> UiR.string.qa_slide_out_right
    QuickAnimation.POP_IN -> UiR.string.qa_pop_in; QuickAnimation.POP_OUT -> UiR.string.qa_pop_out; QuickAnimation.BOUNCE_IN -> UiR.string.qa_bounce_in
    QuickAnimation.SPIN_IN -> UiR.string.qa_spin_in; QuickAnimation.SPIN_OUT -> UiR.string.qa_spin_out; QuickAnimation.ZOOM_IN -> UiR.string.qa_zoom_in
    QuickAnimation.PULSE -> UiR.string.qa_pulse; QuickAnimation.WIGGLE -> UiR.string.qa_wiggle; QuickAnimation.SPIN_LOOP -> UiR.string.qa_spin_loop
    QuickAnimation.FLOAT -> UiR.string.qa_float
}

@StringRes fun styleLabel(s: MotionStyle): Int = when (s) {
    MotionStyle.LINEAR -> UiR.string.ms_linear; MotionStyle.SMOOTH -> UiR.string.ms_smooth; MotionStyle.EASE_IN -> UiR.string.ms_ease_in
    MotionStyle.EASE_OUT -> UiR.string.ms_ease_out; MotionStyle.EASE_IN_OUT -> UiR.string.ms_ease_in_out; MotionStyle.SNAPPY -> UiR.string.ms_snappy
    MotionStyle.OVERSHOOT -> UiR.string.ms_overshoot; MotionStyle.ANTICIPATE -> UiR.string.ms_anticipate; MotionStyle.BOUNCY -> UiR.string.ms_bouncy
    MotionStyle.ELASTIC -> UiR.string.ms_elastic; MotionStyle.GENTLE_SPRING -> UiR.string.ms_gentle_spring; MotionStyle.HOLD -> UiR.string.ms_hold
}

/** Display name of an animatable property (Motion point rows and the + list). */
@StringRes fun propLabel(key: app.dinduy.frame.model.PropKey, effectId: String?, layer: app.dinduy.frame.model.Layer): Int = when (key) {
    app.dinduy.frame.model.PropKey.POSITION -> UiR.string.key_position
    app.dinduy.frame.model.PropKey.ANCHOR -> UiR.string.key_anchor
    app.dinduy.frame.model.PropKey.SCALE -> UiR.string.prop_size
    app.dinduy.frame.model.PropKey.ROTATION -> UiR.string.prop_rotation
    app.dinduy.frame.model.PropKey.SKEW -> UiR.string.key_skew
    app.dinduy.frame.model.PropKey.OPACITY -> UiR.string.prop_opacity
    app.dinduy.frame.model.PropKey.CROP -> UiR.string.key_crop
    app.dinduy.frame.model.PropKey.FILL -> UiR.string.key_fill
    app.dinduy.frame.model.PropKey.STROKE_WIDTH -> UiR.string.prop_stroke_width
    app.dinduy.frame.model.PropKey.FONT_SIZE -> UiR.string.prop_font_size
    app.dinduy.frame.model.PropKey.LETTER_SPACING -> UiR.string.prop_letter_spacing
    app.dinduy.frame.model.PropKey.LINE_HEIGHT -> UiR.string.prop_line_height
    app.dinduy.frame.model.PropKey.CORNER_RADIUS -> UiR.string.prop_corner_radius
    app.dinduy.frame.model.PropKey.INNER_RATIO -> UiR.string.prop_inner_ratio
    app.dinduy.frame.model.PropKey.VOLUME -> UiR.string.prop_volume
    app.dinduy.frame.model.PropKey.EFFECT -> layer.effects.firstOrNull { it.id == effectId }?.let { effectLabel(it.kind) } ?: UiR.string.section_effects
}
