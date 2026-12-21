package tv.volna.live

internal class MapViewport {
    private var width = 0f
    private var height = 0f
    var dx = 0f
        private set
    var dy = 0f
        private set
    var zoom = 1f
        private set
    val scale get() = zoom * minOf(width / 1840f, height / 740f)

    fun resize(w: Int,h: Int) {
        width = w.toFloat()
        height = h.toFloat()
        pan(0f,0f)
    }

    fun pan(x: Float,y: Float) {
        val maxX = (900f*scale - width/2).coerceAtLeast(0f)
        val maxY = (355f*scale - height/2).coerceAtLeast(0f)
        dx = (dx+x).coerceIn(-maxX,maxX)
        dy = (dy+y).coerceIn(-maxY,maxY)
    }

    fun zoomBy(factor: Float, x: Float = width/2, y: Float = height/2) {
        val old = zoom
        zoom = (zoom * factor).coerceIn(1f,8f)
        val ratio = zoom / old - 1
        pan((dx + width/2 - x)*ratio,(dy + height/2 - y)*ratio)
    }
}
