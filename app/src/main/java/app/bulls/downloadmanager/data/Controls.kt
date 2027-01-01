package app.bulls.downloadmanager.data

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import app.bulls.downloadmanager.R

/** What can stand in the bar of the browser. */
enum class BarItem(val label: String, @DrawableRes val icon: Int) {
    ADDRESS("Address", R.drawable.ic_search),
    MENU("Side menu", R.drawable.ic_menu),
    HOME("Start page", R.drawable.ic_home),
    BACK("Back", R.drawable.ic_back),
    FORWARD("Forward", R.drawable.ic_forward),
    RELOAD("Reload", R.drawable.ic_refresh),
    NEW_TAB("New tab", R.drawable.ic_add),
    BOOKMARKS("Bookmarks", R.drawable.ic_star),
    READER("Reading mode", R.drawable.ic_book),
    IMMERSIVE("Immersive mode", R.drawable.ic_fullscreen),
    FIND("Find in page", R.drawable.ic_search),
    SCREENSHOT("Screenshot", R.drawable.ic_screenshot),
    SHARE("Share", R.drawable.ic_share),
    TABS("Tabs", R.drawable.ic_apps),
    MORE("Menu", R.drawable.ic_more),
}

/** What a gesture does. */
enum class GestureAction(val label: String) {
    NOTHING("Nothing"),
    ALL_TABS("Show all tabs"),
    NEW_TAB("New tab"),
    CLOSE_TAB("Close this tab"),
    REOPEN("Bring back the closed tab"),
    RELOAD("Reload"),
    HOME("Start page"),
    IMMERSIVE("Immersive mode"),
    READER("Reading mode"),
    SITE("Controls for this site"),
    BACK("Back"),
    FORWARD("Forward"),
    NEXT_TAB("Next tab"),
    PREVIOUS_TAB("Previous tab"),
    INCOGNITO("New incognito tab"),
    TOP("Top of the page"),
    BOTTOM("End of the page"),
    BOOKMARKS("Bookmarks"),
    HISTORY("History"),
    WEB_APPS("Web apps"),
    DOWNLOADS("Downloads"),
    FIND("Find in page"),
    SCREENSHOT("Screenshot"),
    SHARE("Share"),
    MENU("Open the menu"),
}

/** Where the controls of the browser are, and what they do. */
@Immutable
data class Controls(
    /** Within reach of the thumb. */
    val addressAtBottom: Boolean = true,
    /** From left to right. */
    val bar: List<BarItem> = usualBar,
    /** A swipe sideways over the address goes to the next or previous tab. */
    val swipeTabs: Boolean = true,
    /** A swipe from the bar into the page: up, if the bar is at the bottom. */
    val swipeIn: GestureAction = GestureAction.ALL_TABS,
    /** A swipe from the bar to the edge of the screen. */
    val swipeOut: GestureAction = GestureAction.IMMERSIVE,
    /** Holding the button with the number of tabs. */
    val holdTabs: GestureAction = GestureAction.NEW_TAB,
    /** Tabs of one website become one stack. */
    val groupTabs: Boolean = true,
    /** The address and the buttons share one row. */
    val isCompact: Boolean = false,
    /** What the user draws on a page with two fingers. */
    val gestures: List<OwnGesture> = OwnGestures.usual,
) {
    private val most: Int get() = if (isCompact) MOST_IN_ONE_ROW else MOST_BUTTONS
    val hasRoom: Boolean get() = bar.size - 1 < most

    /** Without the address, which has a row of its own. */
    val buttons: List<BarItem> get() = bar - BarItem.ADDRESS

    /** With the address in it. What does not fit waits until there are two rows again. */
    val compactRow: List<BarItem>
        get() {
            val tooMany = (buttons.size - MOST_IN_ONE_ROW).coerceAtLeast(0)
            return bar - leastNeeded.filter { it in bar }.take(tooMany).toSet()
        }

    fun moved(item: BarItem, by: Int): Controls {
        // In two rows the address is not between the buttons, so nobody moves past it.
        val row = if (isCompact) bar else buttons
        val from = row.indexOf(item)
        val to = from + by
        if (from < 0 || to !in row.indices) return this
        val next = row.toMutableList().apply { add(to, removeAt(from)) }
        if (!isCompact) next.add(bar.indexOf(BarItem.ADDRESS).coerceIn(0, next.size), BarItem.ADDRESS)
        return copy(bar = next)
    }

    fun plus(item: BarItem): Controls {
        if (item in bar || !hasRoom) return this
        val at = bar.indexOf(BarItem.MORE).let { if (it < 0) bar.size else it }
        return copy(bar = bar.toMutableList().apply { add(at, item) })
    }

    /** Without the address or the menu, nobody could come back here. */
    fun without(item: BarItem): Controls = if (item in alwaysThere) this else copy(bar = bar - item)

    /** Of several shapes that fit, the one that fits best. Null if there is none. */
    fun gestureFor(drawing: Drawing): OwnGesture? = gestures.filter { it.drawing.isLike(drawing) }.maxByOrNull { it.drawing.likeness(drawing) }

    fun actionFor(drawing: Drawing): GestureAction? = gestureFor(drawing)?.action

    /** Everything else with two fingers belongs to the page. */
    fun hasGestureToward(dx: Float, dy: Float): Boolean = gestures.any { it.drawing.beginsToward(dx, dy) }

    /** A shape stands for one thing only. */
    fun with(gesture: OwnGesture): Controls {
        if (gesture.action == GestureAction.NOTHING) return this
        val same = gestureFor(gesture.drawing) ?: return copy(gestures = gestures + gesture)
        return copy(gestures = gestures.map { if (it == same) gesture else it })
    }

    fun withoutGesture(gesture: OwnGesture): Controls = copy(gestures = gestures - gesture)

    /** [dy] is how far the finger went down. */
    fun actionFor(dy: Float): GestureAction = if ((dy < 0) == addressAtBottom) swipeIn else swipeOut

    companion object {
        const val MOST_BUTTONS = 7
        const val MOST_IN_ONE_ROW = 5
        private val usualBar = listOf(BarItem.MENU, BarItem.BACK, BarItem.FORWARD, BarItem.ADDRESS, BarItem.NEW_TAB, BarItem.HOME, BarItem.TABS, BarItem.MORE)

        /** In this order they leave a bar that is too short. */
        private val leastNeeded = listOf(
            BarItem.SCREENSHOT, BarItem.FIND, BarItem.SHARE, BarItem.IMMERSIVE, BarItem.READER, BarItem.BOOKMARKS, BarItem.RELOAD, BarItem.FORWARD, BarItem.BACK, BarItem.HOME, BarItem.MENU, BarItem.NEW_TAB, BarItem.TABS,
        )

        /** What was saved for everybody while the bar had fewer buttons. */
        private val olderBars = setOf("MENU,HOME,ADDRESS,TABS,MORE", "2,MENU,HOME,ADDRESS,NEW_TAB,TABS,MORE")

        /** Tells a bar that somebody made like an older one from the older one itself. It is no button, so reading skips it. */
        private const val MARK = "3"

        val alwaysThere = setOf(BarItem.ADDRESS, BarItem.MORE)

        fun writeBar(bar: List<BarItem>): String = (listOf(MARK) + bar.map { it.name }).joinToString(",")

        /** Repairs what is missing or too much, so a damaged entry never locks anybody out. */
        fun readBar(text: String?): List<BarItem> {
            if (text == null || text in olderBars) return usualBar
            val known = text.split(",").mapNotNull { name -> BarItem.entries.firstOrNull { it.name == name } }.distinct()
            val buttons = known.filter { it !in alwaysThere }.take(MOST_BUTTONS - 1)
            val kept = known.filter { it in alwaysThere || it in buttons }.toMutableList()
            if (BarItem.ADDRESS !in kept) kept += BarItem.ADDRESS
            if (BarItem.MORE !in kept) kept += BarItem.MORE
            return kept
        }
    }
}
