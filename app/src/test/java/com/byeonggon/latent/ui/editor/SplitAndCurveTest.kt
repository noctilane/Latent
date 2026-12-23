package com.byeonggon.latent.ui.editor

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import com.byeonggon.latent.appContainer
import com.byeonggon.latent.data.db.MediaItemEntity
import com.byeonggon.latent.data.db.MediaKind
import com.byeonggon.latent.enhance.CurvePoint
import com.byeonggon.latent.enhance.ToneCurve
import com.byeonggon.latent.enhance.ToneCurves
import com.byeonggon.latent.forgetTheApplicationOfEarlierTests
import com.byeonggon.latent.grantLibraryAccess
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowLooper
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SplitAndCurveTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun resetApp() {
        forgetTheApplicationOfEarlierTests()
        ShadowEnvironment.addExternalDir("shared")
        grantLibraryAccess()
    }

    @Test
    fun splitCompareLayoutFitsAndClampsDivider() {
        val layout = SplitCompareLayout(Size(400f, 300f), pictureWidth = 200f, pictureHeight = 100f)
        // Width-limited fit: 400 x 200 centered vertically at y = 50..250.
        assertEquals(0f, layout.picture.left, 0.01f)
        assertEquals(50f, layout.picture.top, 0.01f)
        assertEquals(400f, layout.picture.width, 0.01f)
        assertEquals(200f, layout.picture.height, 0.01f)

        assertEquals(200f, layout.dividerX(0.5f), 0.01f)
        assertEquals(0.5f, layout.splitAt(200f), 0.01f)
        assertEquals(SplitCompareLayout.MIN_SPLIT, layout.splitAt(-50f), 0.001f)
        assertEquals(SplitCompareLayout.MAX_SPLIT, layout.splitAt(999f), 0.001f)
    }

    @Test
    fun viewModelCachesBeforePreviewAcrossToneAdjustments() {
        val app = RuntimeEnvironment.getApplication()
        val container = app.appContainer
        val folder = File(container.storage.root, "2026/2026-12-23").apply { mkdirs() }
        val photo = File(folder, "SPLIT.JPG")
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF708090.toInt()) }
        photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        val id = runBlocking {
            container.database.mediaDao().insert(
                MediaItemEntity(
                    path = photo.absolutePath,
                    fileName = photo.name,
                    kind = MediaKind.PHOTO,
                    sizeBytes = photo.length(),
                    capturedAt = 40_000L,
                    importedAt = 40_000L,
                ),
            )
        }

        val vm = EditorViewModel(app)
        vm.open(id)
        waitUntil { vm.state.value.preview != null }
        assertNull(vm.state.value.beforePreview)

        vm.setSplitCompare(true)
        waitUntil { vm.state.value.beforePreview != null }
        val before = vm.state.value.beforePreview!!
        assertNotNull(before)

        // Adjusting exposure updates the edited preview without re-rendering beforePreview.
        vm.adjust { it.copy(exposure = 0.8f) }
        vm.commit()
        ShadowLooper.idleMainLooper()
        Thread.sleep(60)
        ShadowLooper.idleMainLooper()
        assertSame(before, vm.state.value.beforePreview)

        // Disabling split compare drops beforePreview immediately.
        vm.setSplitCompare(false)
        waitUntil { vm.state.value.beforePreview == null }
        assertNull(vm.state.value.beforePreview)

        // Turning split compare on and undoing back to unedited clears splitCompare automatically.
        vm.setSplitCompare(true)
        waitUntil { vm.state.value.beforePreview != null }
        vm.undo()
        assertTrue(!vm.state.value.splitCompare)
        assertNull(vm.state.value.beforePreview)
        vm.close()
    }

    @Test
    fun curveEditorDisplaysHistogramAndAppliesPresetsPerChannel() {
        var curves by mutableStateOf(ToneCurves())
        val hist = Histogram(
            red = IntArray(64) { (it + 1) * 4 },
            green = IntArray(64) { (64 - it) * 4 },
            blue = IntArray(64) { 60 },
        )

        compose.setContent {
            CurveEditor(
                curves = curves,
                enabled = true,
                onChange = { curves = it },
                onDone = {},
                histogram = hist,
            )
        }

        compose.onNodeWithText("Medium contrast").performScrollTo().performClick()
        assertEquals(CurvePreset.MEDIUM_CONTRAST.curve, curves.all)
        assertTrue(curves.red.isStraight)

        compose.onNodeWithText("Matte").performScrollTo().performClick()
        assertEquals(CurvePreset.MATTE.curve, curves.all)

        // Switching to Red applies preset only to Red channel.
        compose.onNodeWithText("Red").performScrollTo().performClick()
        compose.onNodeWithText("Strong contrast").performScrollTo().performClick()
        assertEquals(CurvePreset.STRONG_CONTRAST.curve, curves.red)
        assertEquals(CurvePreset.MATTE.curve, curves.all)

        compose.onNodeWithText("Linear").performScrollTo().performClick()
        assertEquals(ToneCurve(), curves.red)
    }

    @Test
    fun curveCanvasSingleTapKeepsPointAndDoubleTapRemovesInteriorPoint() {
        val initial = ToneCurve(listOf(CurvePoint(0f, 0f), CurvePoint(0.5f, 0.7f), CurvePoint(1f, 1f)))
        var curves by mutableStateOf(ToneCurves(all = initial))

        compose.setContent {
            CurveEditor(
                curves = curves,
                enabled = true,
                onChange = { curves = it },
                onDone = {},
            )
        }

        val canvas = compose.onNodeWithContentDescription("Tone curve")
        // Single tap on the existing interior point leaves the curve unchanged.
        canvas.performTouchInput {
            click(Offset(width * 0.5f, height * 0.3f))
        }
        assertEquals(initial, curves.all)

        // A quick second tap within 350 ms removes the interior point.
        canvas.performTouchInput {
            advanceEventTime(100L)
            click(Offset(width * 0.5f, height * 0.3f))
        }
        assertEquals(ToneCurve(), curves.all)
    }

    @Test
    fun curveCanvasDoubleTapPreservesEndpointsAndSlowTapsKeepInteriorPoint() {
        val initial = ToneCurve(listOf(CurvePoint(0f, 0f), CurvePoint(0.5f, 0.7f), CurvePoint(1f, 1f)))
        var curves by mutableStateOf(ToneCurves(all = initial))

        compose.setContent {
            CurveEditor(
                curves = curves,
                enabled = true,
                onChange = { curves = it },
                onDone = {},
            )
        }

        val canvas = compose.onNodeWithContentDescription("Tone curve")
        // Double tap on the (0, 0) endpoint keeps it intact.
        canvas.performTouchInput {
            click(Offset(0f, height.toFloat()))
            advanceEventTime(80L)
            click(Offset(0f, height.toFloat()))
        }
        assertEquals(initial, curves.all)

        // Two taps more than 350 ms apart on an interior point leave it intact.
        canvas.performTouchInput {
            click(Offset(width * 0.5f, height * 0.3f))
            advanceEventTime(500L)
            click(Offset(width * 0.5f, height * 0.3f))
        }
        assertEquals(initial, curves.all)
    }

    @Test
    fun splitCompareViewRendersLabelsAndUpdatesSplitOnTap() {
        val before = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).asImageBitmap()
        val after = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).asImageBitmap()
        var split by mutableFloatStateOf(0.5f)

        compose.setContent {
            SplitCompareView(before = before, after = after, split = split, onSplit = { split = it })
        }

        compose.onNodeWithText("Original").assertIsDisplayed()
        compose.onNodeWithText("Edited").assertIsDisplayed()
        compose.onNodeWithContentDescription("Before and after split view").performTouchInput {
            click(Offset(width * 0.25f, height * 0.5f))
        }
        assertTrue("Expected split to move left of 0.5, got $split", split < 0.4f)
    }

    private fun waitUntil(timeoutMs: Long = 10_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertTrue("Condition timed out", predicate())
    }
}
