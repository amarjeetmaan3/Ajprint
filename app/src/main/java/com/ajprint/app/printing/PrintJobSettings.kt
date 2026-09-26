package com.ajprint.app.printing

/**
 * यह फाइल NokoPrint के पूरे "कंट्रोल रूम" (Settings) को हैंडल करेगी।
 * इसमें वो सारे ऑप्शन्स हैं जो हमने मास्टर स्ट्रक्चर में डिस्कस किए थे।
 */
data class PrintJobSettings(
    // 1. Copies
    var copies: Int = 1,
    var collateCopies: Boolean = true,

    // 2. Pages
    var pageMode: PageMode = PageMode.ALL,
    var customRange: String = "", // e.g., "1-5, 8, 11-13"
    var selectedPages: List<Int> = emptyList(), // e.g., [2, 5, 8]
    var reverseOrder: Boolean = false,

    // 3. Multi-page Printing
    var multiPageMode: MultiPageMode = MultiPageMode.SINGLE,

    // 4. Double-Sided Printing
    var duplexMode: DuplexMode = DuplexMode.ONE_SIDED,

    // 5. Size & Layout Options
    var paperSize: String = "A4",
    var pageScaling: PageScaling = PageScaling.SCALE_TO_FIT,
    var orientation: Orientation = Orientation.AUTO,
    var margin: Margin = Margin.NORMAL,
    var position: GridPosition = GridPosition.CENTER,

    // 6. Color Mode
    var isColor: Boolean = false

    var pageScaling: PageScaling = PageScaling.SCALE_TO_FIT,
    var customScalePercent: Int = 100,
)

enum class PageMode { ALL, ODD, EVEN, RANGE, SELECTED }
enum class MultiPageMode { SINGLE, MULTIPLE, POSTER, BOOKLET }
enum class DuplexMode { ONE_SIDED, BOTH_SIDES, MANUALLY }
enum class PageScaling { ACTUAL_SIZE, SCALE_TO_FIT, SHRINK_TO_FIT, CUSTOM }
enum class Orientation { AUTO, PORTRAIT, LANDSCAPE }
enum class Margin { NO_MARGIN, PRINTABLE_AREA, NORMAL, NARROW, WIDE }
enum class GridPosition { 
    TOP_LEFT, TOP_MIDDLE, TOP_RIGHT, 
    MIDDLE_LEFT, CENTER, MIDDLE_RIGHT, 
    BOTTOM_LEFT, BOTTOM_MIDDLE, BOTTOM_RIGHT 
}
