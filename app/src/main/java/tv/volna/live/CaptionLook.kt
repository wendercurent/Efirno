package tv.volna.live

/** Persist the values themselves, so the order of the picker options may change. */
internal data class CaptionLook(
    val size: Int = 100,
    val font: Int = 0,
    val text: Int = 0xffffff,
    val transparency: Int = 0,
    val background: Int = 0x000000,
    val backgroundTransparency: Int = 0,
    val edge: Int = 0
) {
    val foregroundArgb get() = argb(text,transparency)
    val backgroundArgb get() = argb(background,backgroundTransparency)
    val edgeArgb get() = argb(if (text == 0x000000) 0xffffff else 0x000000,transparency)

    fun encode() = listOf(size,font,text,transparency,background,backgroundTransparency,edge).joinToString(",")

    companion object {
        val sizes = listOf(70,85,100,115,130,150,175,200)
        val colours = listOf(0xffffff,0xffe252,0x63e6c6,0x81d4ff,0xa0f378,0xffb0b0,0x000000,0x10243f)
        val textFades = listOf(0,10,20,30,40,50,60,70,80)
        val backFades = listOf(0,10,20,30,40,50,60,70,80,90,100)

        private fun argb(rgb: Int, fade: Int) = (((100 - fade) * 255 + 50) / 100 shl 24) or rgb

        fun decode(encoded: String?): CaptionLook? {
            val v = encoded?.split(",")?.map { it.toIntOrNull() ?: return null } ?: return null
            if (v.size != 7 || v[0] !in sizes || v[1] !in 0..4 || v[2] !in colours ||
                v[3] !in textFades || v[4] !in colours || v[5] !in backFades || v[6] !in 0..2) return null
            return CaptionLook(v[0],v[1],v[2],v[3],v[4],v[5],v[6])
        }
    }
}
