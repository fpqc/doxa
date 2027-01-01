package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.mutableFloatStateOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfVerticalCameraTest {
    private val width = mutableFloatStateOf(800f)
    private val height = mutableFloatStateOf(600f)
    private val header = mutableFloatStateOf(30f)
    private val footer = mutableFloatStateOf(20f)
    private val document = mutableFloatStateOf(1800f)
    private val fit = mutableFloatStateOf(0.75f)

    private fun camera() = PdfVerticalCamera(width, height, header, footer, document, fit)

    @Test
    fun wheelInterruptsDecayEvenWhenNoFurtherGestureArrives() = runTest {
        val camera = camera()
        val decay = Job()
        camera.verticalFlingJob = decay
        camera.isFlinging = true
        camera.isFastFlinging = true
        camera.flingVelocity.x = 60f
        camera.flingVelocity.y = 800f
        camera.scrollWheel(this, scrollDeltaY = 1f, scrollStepPx = 48f)
        assertTrue(decay.isCancelled)
        assertNull(camera.verticalFlingJob)
        assertFalse(camera.isFlinging)
        assertFalse(camera.isFastFlinging)
        assertEquals(0f, camera.flingVelocity.x)
        assertEquals(0f, camera.flingVelocity.y)
        assertEquals(-48f, camera.cameraPanY)
        assertEquals(camera.cameraPanY, camera.panYAnimatable.value)
    }

    @Test
    fun lateDecayCleanupCannotClearTheNextFling() {
        val camera = camera()
        val oldEpoch = camera.cameraEpoch
        val next = camera.takeOverFling()
        camera.isFlinging = true
        camera.flingVelocity.y = -900f
        camera.finishFling(oldEpoch)
        assertTrue(camera.isFlinging)
        assertEquals(-900f, camera.flingVelocity.y)
        camera.finishFling(next)
        assertFalse(camera.isFlinging)
        assertEquals(0f, camera.flingVelocity.y)
    }

    @Test
    fun wheelAtBoundDoesNotTakeOverMotion() = runTest {
        val camera = camera()
        camera.commitRenderedCamera(1f, 0f, header.floatValue)
        val epoch = camera.cameraEpoch
        camera.isFlinging = true
        camera.scrollWheel(this, scrollDeltaY = -1f, scrollStepPx = 48f)
        assertTrue(camera.isFlinging)
        assertEquals(epoch, camera.cameraEpoch)
        assertEquals(header.floatValue, camera.cameraPanY)
    }

    @Test
    fun retainedGestureClampsAgainstCurrentPaneAndFit() {
        val camera = camera()
        val clamp = camera::clampCamera
        assertEquals(Triple(0.75f, 100f, 0f), clamp(0.5f, -500f, 0f))
        width.floatValue = 400f
        fit.floatValue = 1f
        val (zoom, panX, panY) = clamp(0.5f, -500f, 0f)
        assertEquals(1f, zoom)
        assertEquals(0f, panX, 0f)
        assertEquals(0f, panY, 0f)
        assertEquals(Triple(2f, -400f, 0f), clamp(2f, -500f, 0f))
    }

    @Test
    fun panBoundsFollowDocumentRefinementAndChangesToChrome() {
        val camera = camera()
        camera.updatePanBoundsForZoom(1f)
        assertEquals(-1220f, camera.panYAnimatable.lowerBound)
        height.floatValue = 900f
        footer.floatValue = 60f
        document.floatValue = 1000f
        header.floatValue = 50f
        camera.updatePanBoundsForZoom(1f)
        assertEquals(-160f, camera.panYAnimatable.lowerBound)
        assertEquals(50f, camera.panYAnimatable.upperBound)
    }

    @Test
    fun renderedPoseIsPaneLocalAndIndependentOfAnimationTargets() {
        val camera = camera()
        val other = camera()
        val readScale = camera.currentScaleProvider
        camera.commitRenderedCamera(2f, -10f, -200f)
        assertEquals(2f, readScale())
        assertEquals(-10f, camera.cameraPanX)
        assertEquals(-200f, camera.cameraPanY)
        assertEquals(0.75f, camera.zoomAnimatable.value)
        assertEquals(0.75f, other.currentScaleProvider())
        assertEquals(100f, other.cameraPanX)
        assertEquals(0f, other.cameraPanY)
    }
}
