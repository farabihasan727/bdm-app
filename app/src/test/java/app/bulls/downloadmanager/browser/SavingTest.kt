package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.data.DataSaver
import app.bulls.downloadmanager.data.LightTime
import app.bulls.downloadmanager.data.SaverTime
import app.bulls.downloadmanager.util.NetworkState
import org.junit.Assert.assertEquals
import org.junit.Test

class SavingTest {
    private val wifi = NetworkState(online = true, metered = false)
    private val mobile = NetworkState(online = true, metered = true)
    private val saver = DataSaver(SaverTime.MOBILE)
    private val settings = AppSettings(dataSaver = saver)

    @Test fun `leaving the Wi-Fi turns the data saver on`() {
        assertEquals(Saving(null, false), Saving.of(settings, wifi, savesPower = false))
        assertEquals(Saving(saver, false), Saving.of(settings, mobile, savesPower = false))
    }

    @Test fun `the battery saver of the phone makes the browser light, unless the user does not want it`() {
        assertEquals(true, Saving.of(AppSettings(), wifi, savesPower = true).isLight)
        assertEquals(false, Saving.of(AppSettings(light = LightTime.NEVER), wifi, savesPower = true).isLight)
        assertEquals(true, Saving.of(AppSettings(light = LightTime.ALWAYS), wifi, savesPower = false).isLight)
    }
}
