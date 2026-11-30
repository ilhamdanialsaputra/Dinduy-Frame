package app.dinduy.frame.model

internal const val SEC = 1_000_000L

internal fun shapeLayer(
    name: String = "Shape",
    start: TimeUs = 0L,
    duration: TimeUs = 2 * SEC,
    track: Int = 0,
    position: Vec2 = Vec2(540f, 960f),
): Layer = Layer(
    name = name,
    content = LayerContent.Shape(ShapeSpec()),
    size = Vec2(100f, 100f),
    durationUs = duration,
    startUs = start,
    track = track,
    transform = Transform(position = constant(position)),
)

internal fun videoLayer(name: String = "Clip", start: TimeUs = 0L, sourceDuration: TimeUs = 10 * SEC, track: Int = 0): Layer = Layer(
    name = name,
    content = LayerContent.Video("content://media/video/1", sourceDuration, 1920, 1080),
    size = Vec2(1920f, 1080f),
    durationUs = sourceDuration,
    startUs = start,
    track = track,
    source = SourceRange(0L, sourceDuration),
    transform = Transform(position = constant(Vec2(540f, 960f))),
)

internal fun emptyProject(vararg layers: Layer): Project = Project(name = "Test", layers = layers.toList())

internal fun Float.near(expected: Float, eps: Float = 1e-2f) {
    org.junit.Assert.assertEquals(expected, this, eps)
}
