package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.data.DataSaver
import app.bulls.downloadmanager.util.NetworkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** What is being saved at this moment. [data] is null while pages may load everything. */
data class Saving(val data: DataSaver? = null, val isLight: Boolean = false) {
    companion object {
        fun of(settings: AppSettings, network: NetworkState, savesPower: Boolean) =
            Saving(settings.dataSaver.takeIf { it.isOn(network.metered) }, settings.light.isOn(savesPower))
    }
}

/** Follows the settings, the connection and the battery saver of the phone. */
class SavingMode(settings: Flow<AppSettings>, network: Flow<NetworkState>, savesPower: Flow<Boolean>, scope: CoroutineScope) {
    val state: StateFlow<Saving> = combine(settings, network, savesPower, Saving::of).stateIn(scope, SharingStarted.Eagerly, Saving())
    val now: Saving get() = state.value
}
