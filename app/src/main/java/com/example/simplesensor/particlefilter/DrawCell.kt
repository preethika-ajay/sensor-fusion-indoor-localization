    package com.example.simplesensor.particlefilter

object DrawCell {
    private const val SCALE = 0.28f
    fun cm(value: Float): Float = value * SCALE
    val mapWidth: Float = cm(2300f)
    val mapHeight: Float = cm(2350f)

    const val BUILDING_AXIS_BEARING = 335f
    const val REFERENCE_FORWARD_MAP_HEADING = 90f
    const val HEADING_DEADBAND_DEGREES = 3f

    val walls: List<Wall> = listOf(
        Wall(Point(cm(1490f), cm(550f)), Point(cm(1660f), cm(550f))),
        Wall(Point(cm(1750f), cm(550f)), Point(cm(1920f), cm(550f))),
        Wall( Point(cm(1920f), cm(750f)), Point(cm(1920f), cm(550f)))
    )

    const val COLLAPSE_SURVIVOR_FRAC = 0.12f
    const val INJECTION_FRACTION = 0.06f
    const val INJECTION_SPREAD_CM = 120f

    val cells: List<Cell> = listOf(
        Cell("Cell 1", listOf(
            Point(cm(0f),  cm(325f)),
            Point(cm(0f), cm(550f)),
            Point(cm(480f),  cm(550f)),
            Point(cm(480f), cm(325f)),
        )),
        Cell("Cell 2", listOf(
            Point(cm(480f),  cm(325f)),
            Point(cm(480f), cm(550f)),
            Point(cm(960f),  cm(550f)),
            Point(cm(960f), cm(325f)),
        )),
        Cell("Cell 3", listOf(
            Point(cm(960f),  cm(325f)),
            Point(cm(960f), cm(550f)),
            Point(cm(1440f),  cm(550f)),
            Point(cm(1440f), cm(325f)),
        )),
        Cell("Cell 4", listOf(
            Point(cm(1660f), cm(550f)),
            Point(cm(1440f), cm(550f)),
            Point(cm(1440f), cm(325f)),
            Point(cm(1920f), cm(325f)),
            Point(cm(1920f), cm(550f)),
            Point(cm(1750f), cm(550f)),
        )),
        Cell("Cell 5", listOf(
            Point(cm(1660f), cm(550f)),
            Point(cm(1490f), cm(550f)),
            Point(cm(1490f), cm(750f)),
            Point(cm(1920f), cm(750f)),
            Point(cm(1920f), cm(550f)),
            Point(cm(1750f), cm(550f)),
        )),
        Cell("Cell 6", listOf(
            Point(cm(1920f),  cm(0f)),
            Point(cm(1920f), cm(375f)),
            Point(cm(2270f),  cm(375f)),
            Point(cm(2270f), cm(0f)),
        )),
        Cell("Cell 7", listOf(
            Point(cm(1920f),  cm(375f)),
            Point(cm(1920f), cm(750f)),
            Point(cm(2270f),  cm(750f)),
            Point(cm(2270f), cm(375f)),
        )),
        Cell("Cell 8", listOf(
            Point(cm(1920f),  cm(750f)),
            Point(cm(1920f), cm(1130f)),
            Point(cm(2045f),  cm(1130f)),
            Point(cm(2045f), cm(750f)),
        )),
        Cell("Cell A", listOf(
            Point(cm(1920f),  cm(1130f)),
            Point(cm(1150f), cm(1417.5f)),
            Point(cm(1330f),  cm(1550f)),
            Point(cm(2045f), cm(1280f)),
            Point(cm(2045f), cm(1130f)),
        )),
        Cell("Cell B", listOf(
            Point(cm(1150f), cm(1417.5f)),
            Point(cm(1150f), cm(1957.5f)),
            Point(cm(1330f),  cm(1825f)),
            Point(cm(1330f), cm(1550f)),
        )),
        Cell("Cell C", listOf(
            Point(cm(1330f), cm(1825f)),
            Point(cm(1150f), cm(1957.5f)),
            Point(cm(1920f),  cm(2245f)),
            Point(cm(2045f),  cm(2245f)),
            Point(cm(2045f), cm(2095f)),
        )),

    )
}