package app.bulls.downloadmanager.util

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class NetworkState(val online: Boolean, val metered: Boolean)

/** What the phone is doing right now: connection, screen and battery rules. */
class DeviceState(private val context: Context) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val current = MutableStateFlow(NetworkState(online = true, metered = false))
    val network: StateFlow<NetworkState> = current

    init {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        if (connectivity.activeNetwork == null) current.value = NetworkState(online = false, metered = false)
        try {
            connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    current.value = NetworkState(
                        online = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                        metered = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
                    )
                }

                override fun onLost(network: Network) {
                    current.value = NetworkState(online = false, metered = false)
                }
            })
        } catch (_: RuntimeException) {
            // Some phones limit the number of watchers. Downloads then simply assume a connection.
        }
    }

    /**
     * How often one download may report its progress. Everything on the screen follows from these reports, never from
     * single pieces of data. With the screen off nobody sees the numbers, so they are written far less often.
     */
    fun progressInterval(): Long = if (power.isInteractive) 450 else 5_000

    val mayRunFreely: Boolean get() = power.isIgnoringBatteryOptimizations(context.packageName)

    /** Android's own question: may this app keep working with the screen off? */
    @SuppressLint("BatteryLife")
    fun askToRunFreely(): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))

    fun appSettings(): Intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
}
