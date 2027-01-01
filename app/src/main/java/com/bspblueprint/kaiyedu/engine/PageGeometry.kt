package com.bspblueprint.kaiyedu.engine

/**
 * Where a stamp (signature or text) goes on a page.
 * The person taps on the page as it is displayed; PDF pages may be rotated or cropped, so the tap
 * has to be converted into the page's own coordinates.
 */
object PageGeometry {

    /** Lower-left corner and size of the visible page area, in points, plus its rotation in degrees. */
    data class PageBox(val x: Float, val y: Float, val width: Float, val height: Float, val rotation: Int) {
        private val turned get() = normalized == 90 || normalized == 270
        val normalized: Int get() = ((rotation % 360) + 360) % 360
        val shownWidth: Float get() = if (turned) height else width
        val shownHeight: Float get() = if (turned) width else height
    }

    /**
     * The six numbers of the PDF matrix that draws a [w] x [h] point image centred on the tapped spot.
     * [fx] and [fy] are fractions of the displayed page, measured from its top left corner.
     */
    fun stampMatrix(box: PageBox, fx: Float, fy: Float, w: Float, h: Float): FloatArray {
        val left = (fx * box.shownWidth - w / 2).coerceIn(0f, maxOf(0f, box.shownWidth - w))
        val top = (fy * box.shownHeight - h / 2).coerceIn(0f, maxOf(0f, box.shownHeight - h))
        val bottom = box.shownHeight - top - h
        return when (box.normalized) {
            90 -> floatArrayOf(0f, w, -h, 0f, box.x + box.width - bottom, box.y + left)
            180 -> floatArrayOf(-w, 0f, 0f, -h, box.x + box.width - left, box.y + box.height - bottom)
            270 -> floatArrayOf(0f, -w, h, 0f, box.x + bottom, box.y + box.height - left)
            else -> floatArrayOf(w, 0f, 0f, h, box.x + left, box.y + bottom)
        }
    }

    /** A point of the page's own coordinates as x from the left and y from the top of the displayed page. */
    fun shown(box: PageBox, u: Float, v: Float): Pair<Float, Float> {
        val a = u - box.x; val b = v - box.y
        return when (box.normalized) {
            90 -> b to a
            180 -> box.width - a to b
            270 -> box.height - b to box.width - a
            else -> a to box.height - b
        }
    }

    /** The matrix that turns "points from the displayed page's bottom left" into the page's own coordinates. */
    fun shownToPage(box: PageBox): FloatArray {
        val w = box.shownWidth; val h = box.shownHeight
        val m = stampMatrix(box, 0.5f, 0.5f, w, h)
        return floatArrayOf(m[0] / w, m[1] / w, m[2] / h, m[3] / h, m[4], m[5])
    }
}
