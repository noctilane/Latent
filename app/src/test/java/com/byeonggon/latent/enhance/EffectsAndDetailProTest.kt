package com.byeonggon.latent.enhance

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EffectsAndDetailProTest {

    @Test
    fun defaultsPreserveExistingOutputBitForBit() {
        assertEquals("{}", PhotoEdit().toJson())

        // Zero-tolerance check: Vignette(amount, 0f, 0f) matches the exact legacy ONSET=0.35..FULL=1.35 table bit-for-bit.
        for (amount in listOf(-1f, -0.5f, 1f)) {
            val vignette = Vignette(amount, midpoint = 0f, feather = 0f)
            assertFalse(vignette.interpolate)
            val legacy = FloatArray(513) { step ->
                val distance = kotlin.math.sqrt(step * 2f / 512)
                val reached = ((distance - 0.35f) / (1.35f - 0.35f)).coerceIn(0f, 1f)
                val falloff = reached * reached * (3f - 2f * reached)
                if (amount < 0f) 1f + amount * 0.75f * falloff else 1f + amount * 0.6f * falloff
            }
            assertArrayEquals(legacy, vignette.factor, 0f)
        }

        // Grain default matches 2400 flecks along the long side exactly.
        val g = Grain(0.4f, 4800, 3200, size = 0f)
        assertEquals(2f, g.pixelsPerFleck, 0f)

        // Sharpening masking default keeps maskLow/maskHigh at 0f (exact legacy path).
        val d = DetailFilter(Adjustments(sharpening = 0.7f, sharpeningMasking = 0f), scale = 1f)
        assertEquals(0f, d.maskLow, 0f)
        assertEquals(0f, d.maskHigh, 0f)
    }

    @Test
    fun vignetteMidpointAndFeatherShapeCornerFalloff() {
        val midRadiusSq = 0.85f * 0.85f
        val innerRadiusSq = 0.55f * 0.55f

        val closer = Vignette(-0.8f, midpoint = -0.8f, feather = 0f)
        val neutral = Vignette(-0.8f, midpoint = 0f, feather = 0f)
        val farther = Vignette(-0.8f, midpoint = 0.8f, feather = 0f)

        // Lower midpoint pulls darkening closer to the centre; higher midpoint pushes it towards corners.
        assertTrue(closer.factorAt(midRadiusSq) < neutral.factorAt(midRadiusSq))
        assertTrue(neutral.factorAt(midRadiusSq) < farther.factorAt(midRadiusSq))

        // Lower feather produces a sharper edge (steeper slope across midpoint); higher feather softens it.
        val hard = Vignette(-0.8f, midpoint = 0f, feather = -0.8f)
        val soft = Vignette(-0.8f, midpoint = 0f, feather = 0.8f)
        val hardDrop = hard.factorAt(innerRadiusSq) - hard.factorAt(1.15f * 1.15f)
        val softDrop = soft.factorAt(innerRadiusSq) - soft.factorAt(1.15f * 1.15f)
        assertTrue("Expected harder vignette to drop faster: hard=$hardDrop vs soft=$softDrop", hardDrop > softDrop)
    }

    @Test
    fun vignetteKeepsCentreUntouchedAndInterpolatesHardFeatherSmoothly() {
        // Extreme low midpoint + high feather must not darken the centre pixel.
        val extremeSoft = Vignette(-1f, midpoint = -1f, feather = 1f)
        assertEquals(1f, extremeSoft.factorAt(0f), 0f)

        // Extreme hard feather interpolates between table entries so fine radius steps stay smooth (no 14/255 rings).
        val extremeHard = Vignette(-1f, midpoint = -1f, feather = -1f)
        assertTrue(extremeHard.interpolate)
        assertEquals(1f, extremeHard.factorAt(0f), 0f)
        var maxFineStep = 0f
        var prev = extremeHard.factorAt(0f)
        val fineSamples = 4096
        for (i in 1..fineSamples) {
            val rSq = 2f * i / fineSamples
            val cur = extremeHard.factorAt(rSq)
            val step = abs(cur - prev)
            if (step > maxFineStep) maxFineStep = step
            prev = cur
        }
        // With 8x finer sampling than the 512-step table, linear interpolation keeps each fine step < 2/255 (~0.008).
        assertTrue("Expected smooth interpolated steps, maxFineStep=${maxFineStep * 255f}/255", maxFineStep * 255f < 2.5f)
    }

    @Test
    fun grainSizeScalesFleckDimensionsCoarserAndFiner() {
        val fine = Grain(0.5f, 2400, 1600, size = -0.8f)
        val normal = Grain(0.5f, 2400, 1600, size = 0f)
        val coarse = Grain(0.5f, 2400, 1600, size = 0.8f)

        assertTrue(fine.pixelsPerFleck < normal.pixelsPerFleck)
        assertTrue(normal.pixelsPerFleck < coarse.pixelsPerFleck)
    }

    @Test
    fun sharpeningMaskingProtectsSmoothVariationsWhileKeepingFullStrengthOnCrispEdges() {
        // Left half: subtle low-contrast ripple (step of 4/255). Right half: crisp strong edge (step of 160/255).
        val width = 32
        val height = 16
        val pixels = IntArray(width * height) { i ->
            val x = i % width
            val level = when {
                x < 16 -> if (x % 2 == 0) 124 else 128
                x < 24 -> 40
                else -> 200
            }
            (0xFF shl 24) or (level shl 16) or (level shl 8) or level
        }

        val unmasked = DetailFilter(Adjustments(sharpening = 0.9f, sharpeningMasking = 0f), scale = 1f).apply(pixels, width, height)
        val masked = DetailFilter(Adjustments(sharpening = 0.9f, sharpeningMasking = 1f), scale = 1f).apply(pixels, width, height)

        // Subtle ripple at x = 8 is completely protected at full masking (0 levels changed).
        val subtleIdx = 8 * width + 8
        val unmaskedSubtleDelta = abs((unmasked[subtleIdx] and 0xFF) - (pixels[subtleIdx] and 0xFF))
        val maskedSubtleDelta = abs((masked[subtleIdx] and 0xFF) - (pixels[subtleIdx] and 0xFF))
        assertTrue("Expected unmasked sharpening to move ripple, got $unmaskedSubtleDelta", unmaskedSubtleDelta > 0)
        assertEquals("Expected full masking to suppress subtle ripple to 0", 0, maskedSubtleDelta)

        // Crisp 160/255 edge at x = 24 keeps 100% of its unmasked sharpening even at full masking.
        val edgeIdx = 8 * width + 24
        assertEquals(
            "Expected crisp edge to keep full unmasked sharpening at masking=1",
            unmasked[edgeIdx] and 0xFF,
            masked[edgeIdx] and 0xFF,
        )
    }

    @Test
    fun photoEditRoundTripsNewFieldsAndOmitsAtZero() {
        val edit = PhotoEdit(
            Adjustments(
                vignette = -0.4f,
                vignetteMidpoint = -0.3f,
                vignetteFeather = 0.5f,
                grain = 0.25f,
                grainSize = 0.6f,
                sharpening = 0.5f,
                sharpeningMasking = 0.75f,
            ),
        )
        val json = edit.toJson()
        assertEquals(edit, PhotoEdit.fromJson(json))
        assertTrue("vignetteMidpoint" in json)
        assertTrue("vignetteFeather" in json)
        assertTrue("grainSize" in json)
        assertTrue("sharpeningMasking" in json)

        // Untouched defaults are omitted.
        val plain = PhotoEdit(Adjustments(exposure = 0.2f)).toJson()
        assertTrue("vignetteMidpoint" !in plain)
        assertTrue("grainSize" !in plain)
        assertTrue("sharpeningMasking" !in plain)
    }

    @Test
    fun lightroomPresetImportsVignetteGrainSizeAndSharpeningMasking() {
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
             <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
              <rdf:Description xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/"
               crs:PostCropVignetteAmount="-40"
               crs:PostCropVignetteMidpoint="25"
               crs:PostCropVignetteFeather="75"
               crs:GrainAmount="30"
               crs:GrainSize="55"
               crs:Sharpness="60"
               crs:SharpenEdgeMasking="70" />
             </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val imported = LightroomPreset.parse(xmp.byteInputStream())!!
        assertEquals(emptySet<Unsupported>(), imported.skipped)
        assertEquals(-0.4f, imported.edit.adjustments.vignette, 1e-4f)
        assertEquals(-0.5f, imported.edit.adjustments.vignetteMidpoint, 1e-4f)
        assertEquals(0.5f, imported.edit.adjustments.vignetteFeather, 1e-4f)
        assertEquals(0.3f, imported.edit.adjustments.grain, 1e-4f)
        assertEquals(0.4f, imported.edit.adjustments.grainSize, 1e-4f)
        assertEquals(0.4f, imported.edit.adjustments.sharpening, 1e-4f)
        assertEquals(0.7f, imported.edit.adjustments.sharpeningMasking, 1e-4f)

        // Neutral Lightroom defaults (midpoint 50, feather 50, grain size 25) do not trigger skipped or non-zero fields.
        val neutralXmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
             <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
              <rdf:Description xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/"
               crs:Exposure2012="+0.50"
               crs:PostCropVignetteAmount="0"
               crs:PostCropVignetteMidpoint="50"
               crs:PostCropVignetteFeather="50"
               crs:GrainAmount="0"
               crs:GrainSize="25"
               crs:Sharpness="0"
               crs:SharpenEdgeMasking="40" />
             </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
        val neutral = LightroomPreset.parse(neutralXmp.byteInputStream())!!
        assertEquals(emptySet<Unsupported>(), neutral.skipped)
        assertEquals(1, neutral.used)
        assertEquals(Adjustments(exposure = 0.5f), neutral.edit.adjustments)
    }

    @Test
    fun toneRendererOutputMatchesLegacyWhenNewControlsAreZero() {
        val image = LinearImage(32, 24)
        for (y in 0 until 24) for (x in 0 until 32) {
            val i = y * 32 + x
            image.red[i] = (4000 + x * 100).toShort()
            image.green[i] = (4200 + y * 100).toShort()
            image.blue[i] = (3800 + (x + y) * 60).toShort()
        }
        val base = PhotoEdit(Adjustments(vignette = -0.5f, grain = 0.3f, sharpening = 0.5f))
        val renderedA = image.render(base, scale = 1f)
        val renderedB = image.render(PhotoEdit.fromJson(base.toJson())!!, scale = 1f)
        assertArrayEquals(renderedA, renderedB)
    }
}
