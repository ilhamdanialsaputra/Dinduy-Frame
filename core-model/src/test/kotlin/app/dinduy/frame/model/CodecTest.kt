package app.dinduy.frame.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodecTest {
    private fun richProject(): Project {
        val animated = AnimatedProperty(
            Vec2(1f, 2f),
            listOf(
                Keyframe(0L, Vec2(0f, 0f), Easing.CubicBezier(0.1f, 0.2f, 0.3f, 0.4f)),
                Keyframe(SEC, Vec2(5f, 5f), Easing.Spring(200f, 0.6f)),
                Keyframe(2 * SEC, Vec2(9f, 9f), Easing.Hold),
                Keyframe(3 * SEC, Vec2(1f, 1f), Easing.Linear),
            ),
        )
        val shape = shapeLayer("shape").let {
            it.copy(
                transform = it.transform.copy(position = animated),
                blendMode = BlendMode.MULTIPLY,
                effects = listOf(EffectInstance(EffectKind.BLUR, constant(4f))),
            )
        }
        val text = Layer(
            "text",
            LayerContent.Text(
                TextSpec(
                    text = "Hello",
                    fill = FillSpec.Gradient(constant(GradientValue.simple(ArgbColor.WHITE, ArgbColor.BLACK))),
                    outline = StrokeSpec(),
                    shadow = ShadowSpec(),
                    background = TextBackgroundSpec(),
                ),
            ),
            Vec2(400f, 120f), 2 * SEC, track = 1,
        )
        val image = Layer("image", LayerContent.Image("content://i", 100, 100), Vec2(100f, 100f), 2 * SEC, track = 2)
        val gif = Layer("gif", LayerContent.AnimatedImage("content://g", SEC, 50, 50), Vec2(50f, 50f), SEC, track = 3)
        val audio = Layer("audio", LayerContent.Audio("content://a", 5 * SEC), Vec2(1f, 1f), 5 * SEC, track = 4)
        val adjustment = Layer("adj", LayerContent.Adjustment, Vec2(1080f, 1920f), 2 * SEC, track = 5)
        val group = Layer("group", LayerContent.Group(listOf(shapeLayer("child"))), Vec2(1080f, 1920f), 2 * SEC, track = 6)
        return Project(
            name = "Rich",
            layers = listOf(shape, text, image, gif, videoLayer(track = 7), audio, adjustment, group),
            markers = listOf(Marker(SEC, "m")),
            swatches = listOf(ArgbColor.WHITE),
        )
    }

    @Test fun roundTripPreservesEverything() {
        val p = richProject()
        val result = ProjectCodec.decode(ProjectCodec.encode(p))
        assertTrue(result is DecodeResult.Success)
        result as DecodeResult.Success
        assertEquals(emptyList<RepairNote>(), result.repair)
        assertEquals(p, result.project)
    }

    @Test fun emptyAndGarbageAreCorruptNotCrashes() {
        assertTrue(ProjectCodec.decode("") is DecodeResult.Corrupt)
        assertTrue(ProjectCodec.decode("{not json") is DecodeResult.Corrupt)
        assertTrue(ProjectCodec.decode("[]") is DecodeResult.Corrupt)
        assertTrue(ProjectCodec.decode("{\"schemaVersion\":1,\"layers\":5}") is DecodeResult.Corrupt)
    }

    @Test fun truncatedFileIsCorrupt() {
        val text = ProjectCodec.encode(richProject())
        assertTrue(ProjectCodec.decode(text.substring(0, text.length / 2)) is DecodeResult.Corrupt)
    }

    @Test fun newerSchemaIsReportedNotParsed() {
        val r = ProjectCodec.decode("{\"schemaVersion\":99,\"name\":\"x\"}")
        assertTrue(r is DecodeResult.TooNew)
    }

    @Test fun migrationsRunInOrder() {
        val start = JsonObject(mapOf("schemaVersion" to JsonPrimitive(1), "name" to JsonPrimitive("a")))
        val registry = mapOf(
            1 to ProjectMigration { JsonObject(it + ("name" to JsonPrimitive("${(it["name"] as JsonPrimitive).content}b"))) },
            2 to ProjectMigration { JsonObject(it + ("name" to JsonPrimitive("${(it["name"] as JsonPrimitive).content}c"))) },
        )
        val out = ProjectMigrations.migrate(start, target = 3, registry = registry)
        assertEquals("abc", (out["name"] as JsonPrimitive).content)
        assertEquals(3, ProjectMigrations.readVersion(out))
    }

    @Test fun missingMigrationFails() {
        val start = JsonObject(mapOf("schemaVersion" to JsonPrimitive(1)))
        val failed = runCatching { ProjectMigrations.migrate(start, target = 2, registry = emptyMap()) }
        assertTrue(failed.isFailure)
    }

    @Test fun validatorRepairsBrokenLayers() {
        val broken = Layer("x", LayerContent.Shape(ShapeSpec()), Vec2(0f, -5f), 0L, startUs = -SEC)
        val dup = shapeLayer("dup").let { it.copy(id = "same") }
        val dup2 = shapeLayer("dup2", track = 1).copy(id = "same", parentId = "missing")
        val p = Project(name = " ", canvas = CanvasSpec(1081, 1921, 500), layers = listOf(broken, dup, dup2))
        val r = ProjectValidator.repair(p)
        assertTrue(r.wasRepaired)
        val fixed = r.project
        assertEquals("Untitled", fixed.name)
        assertEquals(0, fixed.canvas.width % 2)
        assertTrue(fixed.canvas.fps <= 120)
        assertTrue(fixed.layers.all { it.durationUs >= Layer.MIN_LAYER_US && it.size.x > 0f && it.size.y > 0f && it.startUs >= 0L })
        assertEquals(3, fixed.layers.map { it.id }.toSet().size)
        assertTrue(fixed.layers.all { it.parentId == null })
    }

    @Test fun validatorBreaksParentCycles() {
        val a = shapeLayer("a").copy(id = "a", parentId = "b")
        val b = shapeLayer("b", track = 1).copy(id = "b", parentId = "a")
        val fixed = ProjectValidator.repair(Project(name = "c", layers = listOf(a, b))).project
        assertTrue(fixed.layers.any { it.parentId == null })
    }

    @Test fun decodeRepairsInsteadOfFailing() {
        val broken = Project(name = "p", layers = listOf(shapeLayer().copy(durationUs = 0L)))
        val r = ProjectCodec.decode(ProjectCodec.encode(broken)) as DecodeResult.Success
        assertTrue(r.repair.any { it.code == "duration_fixed" })
        assertEquals(Layer.MIN_LAYER_US, r.project.layers.single().durationUs)
    }

    @Test fun quickAnimationsProduceEditableKeyframes() {
        val canvas = CanvasSpec()
        for (a in QuickAnimation.entries) {
            val l = QuickAnimate.apply(shapeLayer(duration = 4 * SEC), a, canvas)
            assertTrue("${a.id} should animate", l.hasKeyframes())
            val times = l.keyframeTimes()
            assertTrue(times.all { it in 0L..4 * SEC })
        }
    }

    @Test fun fadeInEndsAtRestingOpacity() {
        val l = QuickAnimate.apply(shapeLayer(duration = 4 * SEC), QuickAnimation.FADE_IN, CanvasSpec())
        assertEquals(0f, l.transform.opacity.at(0L), 1e-4f)
        assertEquals(1f, l.transform.opacity.at(2 * SEC), 1e-4f)
    }
}
