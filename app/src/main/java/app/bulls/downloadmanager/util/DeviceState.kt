package app.bulls.downloadmanager.util

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.channels.awaitClose
import androidx.core.content.ContextCompat
import android.content.IntentFilter
import android.content.BroadcastReceiver
import android.annotation.SuppressLint
import android.app.ActivityManager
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

/** Android reports a little less than what is printed on the box: a phone with 4 GB says about 3.6. */
fun tabsFor(memory: Long): Int = when (memory shr 20) {
    in 0..2_900 -> 2
    in 2_901..4_900 -> 4
    in 4_901..9_500 -> 6
    else -> 8
}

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

    /** How many web pages this phone can keep open at the same time without getting slow. */
    val tabsAwake: Int by lazy {
        val manager = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo).totalMem
        if (manager.isLowRamDevice) 2 else tabsFor(memory)
    }

    val savesPower: Boolean get() = power.isPowerSaveMode

    /** The same, and it says when that changes. */
    val powerSaving: Flow<Boolean> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(savesPower)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        trySend(savesPower)
        awaitClose { context.unregisterReceiver(receiver) }
    }.distinctUntilChanged()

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
