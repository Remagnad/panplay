package dev.zenithblue.panvklauncher

import com.winlator.math.XForm
import com.winlator.renderer.ViewTransformation
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewTransformationTest {
    @Test fun fittedInputRemovesLetterboxOffsetBeforeScaling() {
        val view = ViewTransformation()
        view.update(1600, 1000, 1280, 720)
        val input = view.makeInputTransform(XForm.getInstance(), false)

        val topLeft = XForm.transformPoint(input, view.viewOffsetX.toFloat(), view.viewOffsetY.toFloat())
        val bottomRight = XForm.transformPoint(
            input,
            (view.viewOffsetX + view.viewWidth).toFloat(),
            (view.viewOffsetY + view.viewHeight).toFloat()
        )
        assertEquals(0f, topLeft[0], 0.01f)
        assertEquals(0f, topLeft[1], 0.01f)
        assertEquals(1280f, bottomRight[0], 0.1f)
        assertEquals(720f, bottomRight[1], 0.1f)
    }

    @Test fun fullscreenInputUsesIndependentAxisScales() {
        val view = ViewTransformation()
        view.update(1600, 1000, 1280, 720)
        val input = view.makeInputTransform(XForm.getInstance(), true)

        val bottomRight = XForm.transformPoint(input, 1600f, 1000f)
        assertEquals(1280f, bottomRight[0], 0.01f)
        assertEquals(720f, bottomRight[1], 0.01f)
    }

    @Test fun pillarboxedInputMapsVisibleContentEdgesToVirtualEdges() {
        val view = ViewTransformation()
        view.update(1280, 720, 720, 1280)
        val input = view.makeInputTransform(XForm.getInstance(), false)

        val topLeft = XForm.transformPoint(input, view.viewOffsetX.toFloat(), 0f)
        val bottomRight = XForm.transformPoint(
            input,
            (view.viewOffsetX + view.viewWidth).toFloat(),
            view.viewHeight.toFloat()
        )
        assertEquals(0f, topLeft[0], 0.01f)
        assertEquals(0f, topLeft[1], 0.01f)
        assertEquals(720f, bottomRight[0], 0.1f)
        assertEquals(1280f, bottomRight[1], 0.1f)
    }
}
