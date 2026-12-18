package tv.volna.live

import java.io.Reader

/** Only match confirmed Korean editions. A regional MBC service is not the Seoul feed. */
internal object KoreanGuide {
    val sources = listOf("https://epgshare01.online/epgshare01/epg_ripper_KR1.xml.gz",
        "https://epg.wwwsta.com/download/kr.xml.gz")

    val names = mapOf(
        "BBSTV.kr" to "BBS 불교방송", "BTNTV.kr" to "BTN불교TV",
        "CJOnStyle.kr" to "CJ 온스타일", "CJOnStylePlus.kr" to "CJ 온스타일플러스",
        "ChannelA.kr" to "채널A", "EBS1TV.kr" to "EBS", "EBSPlus1.kr" to "EBS플러스1",
        "EBSPlus2.kr" to "EBS플러스2", "EBSKids.kr" to "EBS 키즈",
        "GongyoungHomeShopping.kr" to "공영쇼핑", "GugbangTV.kr" to "KFN",
        "HomeShopping.kr" to "홈&쇼핑", "HyundaiHomeShopping.kr" to "현대홈쇼핑",
        "HyundaiHomeShoppingPlusShop.kr" to "현대홈쇼핑+Shop", "LotteHomeShopping.kr" to "롯데홈쇼핑",
        "MBCDrama.kr" to "MBC드라마", "MTN.kr" to "MTN 머니투데이방송", "NBS.kr" to "NBS한국농업방송",
        "NSHomeShopping.kr" to "NS홈쇼핑", "NationalAssemblyTV.kr" to "국회방송",
        "ShinsegaeTVShopping.kr" to "신세계쇼핑", "ShoppingNT.kr" to "쇼핑엔티",
        "TVChosun.kr" to "TV조선", "TVChosun2.kr" to "TV조선2",
        "WShopping.kr" to "W쇼핑", "WBCTV.kr" to "복지TV"
    )

    // Lost characters cannot be reconstructed. Keep punctuation in genuine questions.
    private val broken = Regex("""\?{3,}|[?][^\s?!.,)"'】\]]|[\u3130-\u318f\uF900-\uFAFF].*\?""")
    fun readable(value: String) = value.isNotBlank() && '\uFFFD' !in value &&
        value != "No Data" && value.any { it.isLetterOrDigit() } && !broken.containsMatchIn(value)

    /** One XMLTV provider writes e.g. "GOLF & PBA". Repair only literal ampersands
     * before spaces, even across buffer boundaries. Leave XML entities intact. */
    class XmlReader(private val source: Reader) : Reader() {
        private val buffer = CharArray(8192)
        private var amp = false
        private var chunk = ""
        private var position = 0

        override fun read(dst: CharArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (position == chunk.length) {
                val n = source.read(buffer)
                if (n < 0 && !amp) return -1
                val raw = (if (amp) "&" else "") + String(buffer,0,n.coerceAtLeast(0))
                amp = n >= 0 && raw.endsWith('&')
                chunk = (if (amp) raw.dropLast(1) else raw).replace("& ", "&amp; ")
                position = 0
            }
            val count = minOf(len,chunk.length - position)
            chunk.toCharArray(dst,off,position,position + count)
            position += count
            return count
        }
        override fun close() = source.close()
    }
}
