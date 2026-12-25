package com.byeonggon.latent.enhance

import org.junit.Assert.assertEquals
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
class LightroomTemplateTest {
    private fun parse(text: String) = LightroomPreset.parse(text.byteInputStream())

    /**
     * A develop preset laid out as Lightroom Classic wrote them before 7.3 (made by hand after that layout: one
     * of Lightroom's own could not be had here), with the settings of the XMP preset [LightroomPresetTest] reads.
     */
    private val template = """
        s = {
        	id = "8F5B3C4E-1111-2222-3333-444455556666",
        	internalName = "Warm Sunset",
        	title = "Warm Sunset",
        	type = "Develop",
        	value = {
        		settings = {
        			Blacks2012 = -5,
        			Clarity2012 = 15,
        			ColorGradeMidtoneHue = 30,
        			ColorGradeMidtoneSat = 10,
        			Contrast2012 = 25,
        			ConvertToGrayscale = false,
        			Dehaze = 5,
        			EnableColorAdjustments = true,
        			EnableDetail = true,
        			EnableEffects = true,
        			EnableSplitToning = true,
        			EnableToneCurve = true,
        			Exposure2012 = 0.4,
        			GradientBasedCorrections = {
        			},
        			GrainAmount = 25,
        			Highlights2012 = -30,
        			HueAdjustmentOrange = 10,
        			IncrementalTemperature = 12,
        			IncrementalTint = -4,
        			LensProfileEnable = 1,
        			LuminanceAdjustmentGreen = 15,
        			PostCropVignetteAmount = -20,
        			ProcessVersion = "6.7",
        			RedHue = 10,
        			Saturation = -10,
        			SaturationAdjustmentBlue = -30,
        			Shadows2012 = 20,
        			Sharpness = 60,
        			SplitToningBalance = -20,
        			SplitToningHighlightHue = 40,
        			SplitToningHighlightSaturation = 20,
        			SplitToningShadowHue = 220,
        			SplitToningShadowSaturation = 30,
        			Temperature = 5500,
        			Texture = 10,
        			ToneCurveName2012 = "Custom",
        			ToneCurvePV2012 = {
        				0,
        				0,
        				64,
        				51,
        				192,
        				204,
        				255,
        				255,
        			},
        			ToneCurvePV2012Red = {
        				0,
        				0,
        				255,
        				255,
        			},
        			Vibrance = 20,
        			Whites2012 = 10,
        		},
        		uuid = "8F5B3C4E-1111-2222-3333-444455556666",
        	},
        	version = 0,
        }
    """.trimIndent()

    /** The settings of [template] as the XMP of a preset has them. */
    private val asXmp = """
        <x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
         <rdf:Description rdf:about="" xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/" crs:ProcessVersion="6.7"
          crs:Exposure2012="+0.40" crs:Contrast2012="+25" crs:Highlights2012="-30" crs:Shadows2012="+20" crs:Whites2012="+10"
          crs:Blacks2012="-5" crs:Texture="+10" crs:Clarity2012="+15" crs:Dehaze="+5" crs:Vibrance="+20" crs:Saturation="-10"
          crs:IncrementalTemperature="+12" crs:IncrementalTint="-4" crs:PostCropVignetteAmount="-20" crs:GrainAmount="25"
          crs:Sharpness="60" crs:HueAdjustmentOrange="+10" crs:SaturationAdjustmentBlue="-30" crs:LuminanceAdjustmentGreen="+15"
          crs:SplitToningShadowHue="220" crs:SplitToningShadowSaturation="30" crs:SplitToningHighlightHue="40"
          crs:SplitToningHighlightSaturation="20" crs:SplitToningBalance="-20" crs:ColorGradeMidtoneHue="30" crs:ColorGradeMidtoneSat="10"
          crs:Temperature="5500" crs:LensProfileEnable="1" crs:RedHue="+10" crs:ConvertToGrayscale="False" crs:ToneCurveName2012="Custom">
          <crs:Name><rdf:Alt><rdf:li xml:lang="x-default">Warm Sunset</rdf:li></rdf:Alt></crs:Name>
          <crs:ToneCurvePV2012><rdf:Seq><rdf:li>0, 0</rdf:li><rdf:li>64, 51</rdf:li><rdf:li>192, 204</rdf:li><rdf:li>255, 255</rdf:li></rdf:Seq></crs:ToneCurvePV2012>
          <crs:ToneCurvePV2012Red><rdf:Seq><rdf:li>0, 0</rdf:li><rdf:li>255, 255</rdf:li></rdf:Seq></crs:ToneCurvePV2012Red>
         </rdf:Description></rdf:RDF></x:xmpmeta>
    """.trimIndent()

    @Test
    fun readsATemplateAsTheSamePresetInXmp() {
        val read = parse(template)!!

        // The two readers come to the same answers: one mapping, two ways of writing the settings down.
        assertEquals(parse(asXmp), read)
        assertEquals("Warm Sunset", read.name)
        assertEquals(0.4f, read.edit.adjustments.exposure, 1e-5f)
        assertEquals(-0.3f, read.edit.mixer.saturation[MixerBand.BLUE.ordinal], 1e-5f)
        assertEquals(listOf(0f, 64 / 255f, 192 / 255f, 1f), read.edit.curves.all.points.map { it.x })
        assertTrue(read.edit.curves.red.isStraight)
        // The panels that are on and the empty list of masks are nothing that was not taken.
        assertEquals(setOf(Unsupported.WHITE_BALANCE, Unsupported.LENS, Unsupported.CALIBRATION), read.skipped)
    }

    @Test
    fun readsTheWaysLuaHasOfWritingTheSameThing() {
        val read = parse(
            "\uFEFFs={title='Quote \\' and \\65\\066C \\\\ end',value={settings={[\"Contrast2012\"]=5e1;Exposure2012=-.5, -- half a stop down\n" +
                "ConvertToGrayscale=true,GrayMixerBlue=-40,ToneCurvePV2012={0,30,255,255,7},MaskGroupBasedCorrections={{What=\"Correction\"}}}}}",
        )!!

        assertEquals("Quote ' and ABC \\ end", read.name)
        assertEquals(0.5f, read.edit.adjustments.contrast, 1e-5f)
        assertEquals(-0.5f, read.edit.adjustments.exposure, 1e-5f)
        assertTrue(read.edit.monochrome)
        assertEquals(-0.4f, read.edit.mixer.luminance[MixerBand.BLUE.ordinal], 1e-5f)
        // A comment put right after a number is not part of it.
        assertEquals(0.4f, parse("s = { value = { settings = { Exposure2012 = 0.4-- a little\n, Contrast2012 = 10--[[ ten ]]\n } } }")!!.edit.adjustments.exposure, 1e-5f)
        // A number left over at the end of a curve is no point.
        assertEquals(listOf(CurvePoint(0f, 30 / 255f), CurvePoint(1f, 1f)), read.edit.curves.all.points)
        assertEquals(setOf(Unsupported.MASKS), read.skipped)
        // Without a title the internal name is the preset's; without either it has none.
        assertEquals("Inner", parse("s = { internalName = \"Inner\", value = { settings = { Contrast2012 = 10 } } }")!!.name)
        assertNull(parse("s = { value = { settings = { Contrast2012 = 10 } } }")!!.name)
    }

    @Test
    fun doesNotTakeWhatIsNoDevelopPreset() {
        // An export preset is the same kind of file.
        assertNull(parse("s = { title = \"For print\", type = \"Export\", value = { settings = { Contrast2012 = 10 } } }"))
        assertNull(parse("s = { title = \"No settings\", type = \"Develop\", value = { uuid = \"x\" } }"))
        assertNull(parse("s = { title = \"Settings are no table\", value = { settings = 3 } }"))
        assertNull(parse("s = 3"))
        // Code is not read, only a table written out.
        assertNull(parse("s = { title = os.getenv(\"HOME\"), value = { settings = { Contrast2012 = 10 } } }"))
        assertNull(parse("s = { value = { settings = { Contrast2012 = 10 + 5 } } }"))
        assertNull(parse("s = { value = { settings = { Contrast2012 = 10 } } } os.exit()"))
        // Cut off, or a string that never ends.
        assertNull(parse("s = { title = \"Warm"))
        assertNull(parse(template.dropLast(40)))
        assertNull(parse("s = { title = \"line\nbreak\", value = { settings = { } } }"))
        // Settings that are there but come to nothing are an empty preset, as with XMP.
        val empty = parse("s = { value = { settings = { Contrast2012 = 0, EnableDetail = true } } }")
        assertNotNull(empty)
        assertEquals(0, empty!!.used)
        assertEquals(emptySet<Unsupported>(), empty.skipped)
    }

    @Test
    fun aFileMadeToExhaustIsRefusedBeforeItDoes() {
        // Tables inside tables without end.
        assertNull(parse("s = " + "{".repeat(200_000)))
        assertNull(parse("s = { value = { settings = { a = " + "{".repeat(40) + "}".repeat(40) + " } } }"))
        // Nothing but values, up to the size that is read at all.
        assertNull(parse("s = { value = { settings = { ToneCurvePV2012 = { " + "1,".repeat(900_000) + " } } } }"))
        // A name or a number as long as the file is one value, and no more than that.
        assertNotNull(parse("s = { title = \"" + "x".repeat(500_000) + "\", value = { settings = { Contrast2012 = " + "9".repeat(500_000) + " } } }"))
    }

    @Test
    fun anyBytesAfterTheStartOfATemplateAreReadOrRefusedWithoutFailing() {
        val random = Random(20261224)
        val pieces = listOf("{", "}", "=", ",", ";", "[", "]", "\"", "'", "\\", "--", "\n", " ", "true", "false", "nil", "settings", "value", "title", "1", "-", ".5", "e9", "x", "\u0000", "é")
        repeat(3_000) {
            val text = buildString {
                append("s = {")
                repeat(random.nextInt(60)) { append(pieces[random.nextInt(pieces.size)]) }
            }
            // No exception gets out, whatever comes of it.
            parse(text)
            parse(template.take(random.nextInt(template.length)) + text)
        }
    }
}
