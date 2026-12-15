package com.ajprint.app.printing

data class PrintJobSettings(
    var copies: Int = 1,
    var collateCopies: Boolean = true,

    var pageMode: PageMode = PageMode.ALL,
    var customRange: String = "",
    var selectedPages: List<Int> = emptyList(),
    var reverseOrder: Boolean = false,

    var multiPageMode: MultiPageMode = MultiPageMode.SINGLE,
    var duplexMode: DuplexMode = DuplexMode.ONE_SIDED,

    // Paper profiles are normalized names: A4, Letter, Legal, 4x6, 58mm, 80mm.
    var paperSize: String = "A4",
    var pageScaling: PageScaling = PageScaling.SCALE_TO_FIT,
    var customScalePercent: Int = 100,
    var orientation: Orientation = Orientation.AUTO,
    var margin: Margin = Margin.NORMAL,
    var position: GridPosition = GridPosition.CENTER,

    // The current USB/Bluetooth ESC/POS transport is monochrome.
    var isColor: Boolean = false,
    var targetDpi: Int = 300,
    var thermalWidthDots: Int = 576,
    var rasterDithering: Boolean = true,
    var rasterThreshold: Int = 160
) {
    init {
        require(copies in 1..999) { "Copies must be between 1 and 999" }
        require(targetDpi in 72..600) { "Print DPI must be between 72 and 600" }
        require(thermalWidthDots in 8..65535) { "Thermal print width is invalid" }
        require(rasterThreshold in 0..255) { "Raster threshold is invalid" }
    }
}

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
