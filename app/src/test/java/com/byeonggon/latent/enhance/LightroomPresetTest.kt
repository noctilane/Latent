package com.byeonggon.latent.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LightroomPresetTest {
    private fun parse(xml: String) = LightroomPreset.parse(xml.byteInputStream())

    /** A preset as Lightroom writes it: the settings as attributes, the name and the curve as elements. */
    private val preset = """
        <?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
        <x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="Adobe XMP Core 7.0-c000">
         <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
          <rdf:Description rdf:about=""
            xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/"
           crs:PresetType="Normal"
           crs:UUID="8F5B3C4E-1111-2222-3333-444455556666"
           crs:SupportsAmount="True"
           crs:Version="14.0"
           crs:ProcessVersion="11.0"
           crs:Exposure2012="+0.40"
           crs:Contrast2012="+25"
           crs:Highlights2012="-30"
           crs:Shadows2012="+20"
           crs:Whites2012="+10"
           crs:Blacks2012="-5"
           crs:Texture="+10"
           crs:Clarity2012="+15"
           crs:Dehaze="+5"
           crs:Vibrance="+20"
           crs:Saturation="-10"
           crs:IncrementalTemperature="+12"
           crs:IncrementalTint="-4"
           crs:PostCropVignetteAmount="-20"
           crs:GrainAmount="25"
           crs:Sharpness="60"
           crs:HueAdjustmentOrange="+10"
           crs:SaturationAdjustmentBlue="-30"
           crs:LuminanceAdjustmentGreen="+15"
           crs:SplitToningShadowHue="220"
           crs:SplitToningShadowSaturation="30"
           crs:SplitToningHighlightHue="40"
           crs:SplitToningHighlightSaturation="20"
           crs:SplitToningBalance="-20"
           crs:ColorGradeMidtoneHue="30"
           crs:ColorGradeMidtoneSat="10"
           crs:Temperature="5500"
           crs:LensProfileEnable="1"
           crs:RedHue="+10"
           crs:HasSettings="True">
           <crs:Name>
            <rdf:Alt>
             <rdf:li xml:lang="x-default">Warm Sunset</rdf:li>
            </rdf:Alt>
           </crs:Name>
           <crs:ShortName>
            <rdf:Alt>
             <rdf:li xml:lang="x-default"/>
            </rdf:Alt>
           </crs:ShortName>
           <crs:ToneCurvePV2012>
            <rdf:Seq>
             <rdf:li>0, 0</rdf:li>
             <rdf:li>64, 51</rdf:li>
             <rdf:li>192, 204</rdf:li>
             <rdf:li>255, 255</rdf:li>
            </rdf:Seq>
           </crs:ToneCurvePV2012>
           <crs:ToneCurvePV2012Red>
            <rdf:Seq>
             <rdf:li>0, 0</rdf:li>
             <rdf:li>255, 255</rdf:li>
            </rdf:Seq>
           </crs:ToneCurvePV2012Red>
          </rdf:Description>
         </rdf:RDF>
        </x:xmpmeta>
        <?xpacket end="w"?>
    """.trimIndent()

    @Test
    fun readsTheSettingsOfAPresetOntoTheScalesOfThisApp() {
        val read = parse(preset)!!

        assertEquals("Warm Sunset", read.name)
        val adjustments = read.edit.adjustments
        assertEquals(0.4f, adjustments.exposure, 1e-5f)
        assertEquals(0.25f, adjustments.contrast, 1e-5f)
        assertEquals(-0.3f, adjustments.highlights, 1e-5f)
        assertEquals(0.2f, adjustments.shadows, 1e-5f)
        assertEquals(0.1f, adjustments.whites, 1e-5f)
        assertEquals(-0.05f, adjustments.blacks, 1e-5f)
        assertEquals(0.1f, adjustments.texture, 1e-5f)
        assertEquals(0.15f, adjustments.clarity, 1e-5f)
        assertEquals(0.05f, adjustments.dehaze, 1e-5f)
        assertEquals(0.2f, adjustments.vibrance, 1e-5f)
        assertEquals(-0.1f, adjustments.saturation, 1e-5f)
        assertEquals(0.12f, adjustments.temperature, 1e-5f)
        assertEquals(-0.04f, adjustments.tint, 1e-5f)
        assertEquals(-0.2f, adjustments.vignette, 1e-5f)
        assertEquals(0.25f, adjustments.grain, 1e-5f)
        assertEquals(0.4f, adjustments.sharpening, 1e-5f)
    }

    @Test
    fun readsTheColourMixerGradingAndCurves() {
        val edit = parse(preset)!!.edit

        assertEquals(0.1f, edit.mixer.hue[MixerBand.ORANGE.ordinal], 1e-5f)
        assertEquals(-0.3f, edit.mixer.saturation[MixerBand.BLUE.ordinal], 1e-5f)
        assertEquals(0.15f, edit.mixer.luminance[MixerBand.GREEN.ordinal], 1e-5f)
        assertEquals(0f, edit.mixer.hue[MixerBand.RED.ordinal], 0f)
        assertEquals(Tint(220f, 0.3f), edit.grading.shadows)
        assertEquals(Tint(40f, 0.2f), edit.grading.highlights)
        assertEquals(Tint(30f, 0.1f), edit.grading.midtones)
        assertEquals(-0.2f, edit.grading.balance, 1e-5f)
        assertEquals(listOf(0f, 64 / 255f, 192 / 255f, 1f), edit.curves.all.points.map { it.x })
        assertEquals(51 / 255f, edit.curves.all.points[1].y, 1e-5f)
        // A curve that is the diagonal is no curve.
        assertTrue(edit.curves.red.isStraight)
        assertTrue(edit.changesColors)
    }

    @Test
    fun saysWhatItCouldNotTakeAndCountsWhatItDid() {
        val read = parse(preset)!!

        assertEquals(setOf(Unsupported.WHITE_BALANCE, Unsupported.LENS, Unsupported.CALIBRATION), read.skipped)
        // 17 adjustments, 3 mixer values, 3 + 1 grading hues and amounts, the balance, one curve.
        assertTrue("used ${read.used}", read.used in 25..32)
    }

    @Test
    fun readsSettingsWrittenAsElementsAndUnderAnotherPrefix() {
        val read = parse(
            """
            <x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
             <rdf:Description rdf:about="" xmlns:cr="http://ns.adobe.com/camera-raw-settings/1.0/" cr:Contrast2012="+50">
              <cr:Exposure2012>-1.25</cr:Exposure2012>
              <cr:ConvertToGrayscale>True</cr:ConvertToGrayscale>
              <cr:GrayMixerBlue>-40</cr:GrayMixerBlue>
             </rdf:Description></rdf:RDF></x:xmpmeta>
            """.trimIndent(),
        )!!

        assertEquals(-1.25f, read.edit.adjustments.exposure, 1e-5f)
        assertEquals(0.5f, read.edit.adjustments.contrast, 1e-5f)
        assertTrue(read.edit.monochrome)
        // In black and white the mix of the colours is the gray mixer's.
        assertEquals(-0.4f, read.edit.mixer.luminance[MixerBand.BLUE.ordinal], 1e-5f)
        assertNull(read.name)
    }

    @Test
    fun holdsValuesToTheRangeOfTheSliders() {
        val edit = parse("""<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/" crs:Exposure2012="+5.0" crs:Contrast2012="-250" crs:GrainAmount="-5" crs:Sharpness="300"/></rdf:RDF>""")!!.edit

        assertEquals(3f, edit.adjustments.exposure, 0f)
        assertEquals(-1f, edit.adjustments.contrast, 0f)
        assertEquals(0f, edit.adjustments.grain, 0f)
        assertEquals(1f, edit.adjustments.sharpening, 0f)
    }

    @Test
    fun doesNotTakeFilesThatAreNotSettings() {
        assertNull(parse("not xml at all"))
        assertNull(parse("""<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about=""/></rdf:RDF></x:xmpmeta>"""))
        assertNull(parse(""))
        // A preset of nothing but zeroes is a preset, though an empty one.
        val empty = parse("""<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/" crs:Contrast2012="0" crs:Name="x"/></rdf:RDF>""")
        assertNotNull(empty)
        assertEquals(0, empty!!.used)
        assertTrue(!empty.edit.changesColors)
    }

    private val look = PhotoEdit(
        adjustments = Adjustments(
            exposure = 0.4f, contrast = 0.25f, highlights = -0.3f, shadows = 0.2f, whites = 0.1f, blacks = -0.05f,
            temperature = 0.12f, tint = -0.04f, vibrance = 0.2f, saturation = -0.1f, texture = 0.1f, clarity = 0.15f, dehaze = 0.05f,
            vignette = -0.2f, vignetteMidpoint = 0.5f, vignetteFeather = -0.5f, grain = 0.25f, grainSize = -0.6f,
            sharpening = 0.4f, sharpeningMasking = 0.3f, noiseReduction = 0.2f, colorNoiseReduction = 0.35f,
        ),
        curves = ToneCurves(
            all = ToneCurve(listOf(CurvePoint(0f, 0f), CurvePoint(64 / 255f, 51 / 255f), CurvePoint(192 / 255f, 204 / 255f), CurvePoint(1f, 1f))),
            blue = ToneCurve(listOf(CurvePoint(0f, 20 / 255f), CurvePoint(1f, 235 / 255f))),
        ),
        mixer = ColorMixer(
            hue = List(8) { if (it == MixerBand.ORANGE.ordinal) 0.1f else 0f },
            saturation = List(8) { if (it == MixerBand.BLUE.ordinal) -0.3f else 0f },
            luminance = List(8) { if (it == MixerBand.GREEN.ordinal) 0.15f else 0f },
        ),
        grading = ColorGrading(shadows = Tint(220f, 0.3f), midtones = Tint(30f, 0.1f), highlights = Tint(40f, 0.2f), balance = -0.2f),
    )

    @Test
    fun writesALookThatReadsBackAsItself() {
        val read = parse(LightroomPreset.write("Warm Sunset", look))!!

        assertEquals("Warm Sunset", read.name)
        assertEquals(look, read.edit)
        assertEquals(emptySet<Unsupported>(), read.skipped)
        // In black and white the mix of the colours goes into the gray mixer and comes back from it.
        val mono = look.copy(monochrome = true)
        val text = LightroomPreset.write("Mono", mono)
        assertTrue(text, "crs:ConvertToGrayscale=\"True\"" in text && "crs:GrayMixerGreen=\"+15\"" in text && "LuminanceAdjustment" !in text)
        assertEquals(mono, parse(text)!!.edit)
    }

    @Test
    fun writesTheNumbersAsThePresetTheyWereReadFromHasThem() {
        // What was read from the preset above (made by hand after Lightroom's, as its own could not be had here) goes
        // back out in the same words: each setting of it that this app takes stands in the file again as it stood there.
        val text = LightroomPreset.write("Warm Sunset", parse(preset)!!.edit, uuid = "0123456789ABCDEF0123456789ABCDEF")

        val taken = listOf(
            "Exposure2012=\"+0.40\"", "Contrast2012=\"+25\"", "Highlights2012=\"-30\"", "Shadows2012=\"+20\"", "Whites2012=\"+10\"",
            "Blacks2012=\"-5\"", "Texture=\"+10\"", "Clarity2012=\"+15\"", "Dehaze=\"+5\"", "Vibrance=\"+20\"", "Saturation=\"-10\"",
            "IncrementalTemperature=\"+12\"", "IncrementalTint=\"-4\"", "PostCropVignetteAmount=\"-20\"", "GrainAmount=\"25\"", "Sharpness=\"60\"",
            "HueAdjustmentOrange=\"+10\"", "SaturationAdjustmentBlue=\"-30\"", "LuminanceAdjustmentGreen=\"+15\"",
            "SplitToningShadowHue=\"220\"", "SplitToningShadowSaturation=\"30\"", "SplitToningHighlightHue=\"40\"",
            "SplitToningHighlightSaturation=\"20\"", "SplitToningBalance=\"-20\"", "ColorGradeMidtoneHue=\"30\"", "ColorGradeMidtoneSat=\"10\"",
        )
        for (setting in taken) {
            assertTrue(setting, "   crs:$setting\n" in text)
            assertTrue("$setting stands in the preset it was read from", "crs:$setting" in preset)
        }
        assertTrue(text, "<crs:ToneCurvePV2012>\n    <rdf:Seq>\n     <rdf:li>0, 0</rdf:li>\n     <rdf:li>64, 51</rdf:li>" in text)
        assertTrue(text, "crs:UUID=\"0123456789ABCDEF0123456789ABCDEF\"" in text && "crs:PresetType=\"Normal\"" in text && "crs:ProcessVersion=\"11.0\"" in text)
        // What the preset asked for and this app does not do is not made up on the way out.
        for (absent in listOf("crs:Temperature=", "LensProfileEnable", "RedHue", "ToneCurvePV2012Red")) assertFalse(absent, absent in text)
    }

    @Test
    fun writesOnlyWhatTheLookMoves() {
        val text = LightroomPreset.write("Nothing", PhotoEdit())

        assertFalse(text, Regex("crs:(Exposure|Contrast|Sharpness|Grain|PostCrop|Hue|Split|ToneCurve|Luminance|ConvertTo)").containsMatchIn(text))
        val read = parse(text)!!
        assertEquals(PhotoEdit(), read.edit)
        assertEquals(0, read.used)
        // A vignette brings its midpoint and feather, at Lightroom's own middle where they are untouched; nothing else does.
        val vignette = LightroomPreset.write("Vignette", PhotoEdit(adjustments = Adjustments(vignette = 0.3f, grainSize = 0.5f, sharpeningMasking = 0.5f)))
        assertTrue(vignette, "crs:PostCropVignetteMidpoint=\"50\"" in vignette && "crs:PostCropVignetteFeather=\"50\"" in vignette)
        assertFalse(vignette, "GrainSize" in vignette || "SharpenEdgeMasking" in vignette)
    }

    @Test
    fun anyLookComesBackTheSameToLightroomsSteps() {
        val random = Random(20261224)
        fun slider() = (random.nextFloat() * 2.4f - 1.2f).let { if (random.nextInt(4) == 0) 0f else it }
        fun curve(): ToneCurve {
            if (random.nextBoolean()) return ToneCurve()
            val xs = List(random.nextInt(1, 6)) { random.nextFloat() }.sorted()
            // Away from the diagonal by more than a rounding, so that it is a curve on the way back too.
            return ToneCurve(listOf(CurvePoint(0f, 0.2f)) + xs.map { CurvePoint(it, random.nextFloat()) } + CurvePoint(1f, 0.9f))
        }
        repeat(300) { round ->
            val edit = PhotoEdit(
                adjustments = Adjustments(
                    exposure = slider() * 6, contrast = slider(), highlights = slider(), shadows = slider(), whites = slider(), blacks = slider(),
                    temperature = slider(), tint = slider(), vibrance = slider(), saturation = slider(), texture = slider(), clarity = slider(),
                    dehaze = slider(), vignette = slider(), vignetteMidpoint = slider(), vignetteFeather = slider(), grain = slider(),
                    grainSize = slider(), glow = slider(), sharpening = slider(), sharpeningMasking = slider(), noiseReduction = slider(),
                    colorNoiseReduction = slider(),
                ),
                curves = ToneCurves(curve(), curve(), curve(), curve()),
                mixer = ColorMixer(List(8) { slider() }, List(8) { slider() }, List(8) { slider() }),
                grading = ColorGrading(Tint(slider() * 720, slider()), Tint(slider() * 720, slider()), Tint(slider() * 720, slider()), slider()),
                monochrome = random.nextBoolean(),
            )
            val written = LightroomPreset.write("Look $round", edit, uuid = "U")
            val read = parse(written)!!

            assertEquals("round $round", emptySet<Unsupported>(), read.skipped)
            // Read back and written again it is the same file: nothing more is lost than the first rounding.
            assertEquals("round $round", written, LightroomPreset.write("Look $round", read.edit, uuid = "U"))
            // And that rounding is no more than half a step of the coarsest slider (grain size below its middle, 1/25).
            val before = edit.adjustments
            val after = read.edit.adjustments
            assertEquals("round $round", before.contrast.coerceIn(-1f, 1f), after.contrast, 0.0051f)
            assertEquals("round $round", before.exposure.coerceIn(-3f, 3f), after.exposure, 0.0051f)
            assertEquals("round $round", before.sharpening.coerceIn(0f, 1f), after.sharpening, 0.0034f)
            if (after.grain > 0f) assertEquals("round $round", before.grainSize.coerceIn(-1f, 1f), after.grainSize, 0.0201f)
        }
    }

    @Test
    fun whatIsNoNumberIsWrittenAsUntouchedAndANameAsXml() {
        val broken = PhotoEdit(
            adjustments = Adjustments(exposure = Float.NaN, contrast = Float.NaN, vignette = 0.5f, vignetteMidpoint = Float.NaN, grain = Float.POSITIVE_INFINITY, grainSize = Float.NaN),
            curves = ToneCurves(all = ToneCurve(listOf(CurvePoint(0f, Float.NaN), CurvePoint(1f, 0.5f)))),
            mixer = ColorMixer(hue = List(8) { Float.NaN }),
            grading = ColorGrading(shadows = Tint(Float.NaN, 0.5f), balance = Float.NEGATIVE_INFINITY),
        )

        val text = LightroomPreset.write("Tom & <Jerry> \"x\"\nsecond line\u0001\uD83D", broken)

        assertFalse(text, "NaN" in text || "Infinity" in text || "ToneCurvePV2012" in text)
        val read = parse(text)!!
        assertEquals("Tom & <Jerry> \"x\" second line", read.name)
        assertEquals(Adjustments(vignette = 0.5f, grain = 1f), read.edit.adjustments)
        assertEquals(Tint(0f, 0.5f), read.edit.grading.shadows)
        assertEquals(-1f, read.edit.grading.balance, 0f)
    }

    @Test
    fun saysWhatOfAnEditAPresetHasNoPlaceFor() {
        assertEquals(emptySet<LeftOut>(), LightroomPreset.leftOut(look))
        // Crop and straightening are the photo's, not a look's, and a LUT dosed to nothing is none.
        assertEquals(emptySet<LeftOut>(), LightroomPreset.leftOut(look.copy(framing = Framing(angle = 2f), lut = LutLook("a", intensity = 0f))))
        val more = look.copy(
            adjustments = look.adjustments.copy(glow = 0.3f),
            lut = LutLook("a"),
            spots = listOf(Spot(0.5f, 0.5f, 0.05f, 0.6f, 0.5f)),
        )
        assertEquals(setOf(LeftOut.LUT, LeftOut.SPOTS, LeftOut.GLOW), LightroomPreset.leftOut(more))
        assertEquals(look, parse(LightroomPreset.write("More", more))!!.edit)
        // The old auto correction is part of an older edit's look, and a preset has no word for it.
        assertEquals(setOf(LeftOut.OLD_AUTO), LightroomPreset.leftOut(PhotoEdit(autoEnhance = true)))
    }

    /** A file made to be large: its curve would be kept with the filter, and a filter that large is not read back. */
    @Test
    fun aListOfMorePointsThanACurveHasIsNoCurve() {
        fun preset(points: Int) = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">" +
            "<rdf:Description xmlns:crs=\"http://ns.adobe.com/camera-raw-settings/1.0/\" crs:Contrast2012=\"+20\"><crs:ToneCurvePV2012><rdf:Seq>" +
            (0 until points).joinToString("") { "<rdf:li>${it * 255 / (points - 1)}, ${it * 200 / (points - 1)}</rdf:li>" } +
            "</rdf:Seq></crs:ToneCurvePV2012></rdf:Description></rdf:RDF></x:xmpmeta>"

        assertEquals(256, parse(preset(256))!!.edit.curves.all.points.size)
        val large = parse(preset(257))!!
        assertTrue(large.edit.curves.all.isStraight)
        assertEquals(0.2f, large.edit.adjustments.contrast, 1e-5f)
        assertEquals(1, large.used)
        // Said, as any setting that is not taken.
        assertEquals(setOf(Unsupported.OTHER), large.skipped)
        assertEquals(emptySet<Unsupported>(), parse(preset(256))!!.skipped)
    }
}
