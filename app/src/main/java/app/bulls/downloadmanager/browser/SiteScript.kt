package app.bulls.downloadmanager.browser

/** The scripts behind the controls for a site and the data saver. They are in app/src/main/scripts and do nothing until they are asked. */
object SiteScript {
    const val COPY = "copy.js"
    const val EDIT = "edit.js"
    const val SAVER = "saver.js"

    const val STOP_COPY = "window.__bullsCopy&&window.__bullsCopy.off()"
    const val START_EDIT = "\nwindow.__bullsEdit.start()"
    const val STOP_EDIT = "window.__bullsEdit&&window.__bullsEdit.stop()"
    fun step(name: String) = "window.__bullsEdit?window.__bullsEdit.step('$name'):0"
}
