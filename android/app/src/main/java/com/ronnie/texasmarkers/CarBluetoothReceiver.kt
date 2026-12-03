package com.ronnie.texasmarkers

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Starts drive mode when the phone connects to one of your cars over Bluetooth, and stops it
 * when it disconnects. Android delivers these connection events even when the app isn't open.
 */
class CarBluetoothReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val settings = Settings(context)
        if (!settings.autoStart) return
        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        if (device.address !in settings.carAddresses) return

        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> DriveService.start(context)
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> DriveService.stop(context)
        }
    }
}

/** The few choices the phone screen saves. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Bluetooth addresses of your cars; drive mode starts when the phone connects to any of them. */
    var carAddresses: Set<String>
        get() = prefs.getStringSet("car_addresses", null)
            ?: setOfNotNull(prefs.getString("car_address", null)) // saved by older versions: one car
        set(value) = prefs.edit().putStringSet("car_addresses", value.toSet()).remove("car_address").apply()

    /** Names to show for those cars, by address. */
    fun carName(address: String): String? = prefs.getString("car_name_$address", null)
        ?: prefs.getString("car_name", null).takeIf { prefs.getString("car_address", null) == address }

    fun setCar(address: String, name: String, chosen: Boolean) {
        prefs.edit().putString("car_name_$address", name).apply()
        carAddresses = if (chosen) carAddresses + address else carAddresses - address
    }

    /** "Volvo XC60" or "Volvo XC60 or Jeep Uconnect"; null when no car is chosen. */
    val carNames: String?
        get() = carAddresses.map { carName(it) ?: it }.sorted().takeIf { it.isNotEmpty() }?.joinToString(" or ")

    var autoStart: Boolean
        get() = prefs.getBoolean("auto_start", true)
        set(value) = prefs.edit().putBoolean("auto_start", value).apply()

    /** The text-to-speech voice to read markers with; null picks the best one automatically. */
    var voiceName: String?
        get() = prefs.getString("voice_name", null)
        set(value) = prefs.edit().putString("voice_name", value).apply()

    /** Say "Now entering Travis County…" with a few facts when you cross a county line. */
    var announceCounties: Boolean
        get() = prefs.getBoolean("announce_counties", true)
        set(value) = prefs.edit().putBoolean("announce_counties", value).apply()

    /** 1.0 is the engine's normal speed. */
    var speechRate: Float
        get() = prefs.getFloat("speech_rate", 0.95f)
        set(value) = prefs.edit().putFloat("speech_rate", value).apply()
}
