package uz.nukus.antiradar.service

import android.Manifest
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import uz.nukus.antiradar.data.RadarSettings
import uz.nukus.antiradar.engine.RadarStateHolder

class PowerBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val settings = RadarSettings(context)

        if (action == BluetoothDevice.ACTION_ACL_CONNECTED || action == BluetoothDevice.ACTION_ACL_DISCONNECTED) {
            if (!settings.autoStartOnBluetooth) return
            if (!isCarOrAudioBluetooth(context, intent)) return
            if (action == BluetoothDevice.ACTION_ACL_DISCONNECTED) {
                if (RadarStateHolder.state.value.isRunning) {
                    val stopIntent = Intent(context, RadarService::class.java).apply {
                        this.action = RadarService.ACTION_STOP
                    }
                    runCatching { context.startService(stopIntent) }
                }
            } else {
                startRadarIfPermitted(context)
            }
            return
        }

        if (action == Intent.ACTION_POWER_DISCONNECTED) {
            if (settings.autoStopOnPower && RadarStateHolder.state.value.isRunning) {
                val stopIntent = Intent(context, RadarService::class.java).apply {
                    this.action = RadarService.ACTION_STOP
                }
                runCatching { context.startService(stopIntent) }
            }
            return
        }

        if (action != Intent.ACTION_POWER_CONNECTED && action != Intent.ACTION_BOOT_COMPLETED) return
        if (action == Intent.ACTION_BOOT_COMPLETED && Build.VERSION.SDK_INT >= 35) return
        if (!settings.autoStartOnPower) return
        startRadarIfPermitted(context)
    }

    private fun startRadarIfPermitted(context: Context) {
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine) return

        val serviceIntent = Intent(context, RadarService::class.java).apply {
            this.action = RadarService.ACTION_START
        }
        runCatching {
            ContextCompat.startForegroundService(context, serviceIntent)
        }
    }

    @Suppress("DEPRECATION")
    private fun isCarOrAudioBluetooth(context: Context, intent: Intent): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val hasBt = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasBt) return false
        }
        val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
        val btClass = runCatching { device?.bluetoothClass }.getOrNull() ?: return true
        return btClass.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO ||
            btClass.majorDeviceClass == BluetoothClass.Device.Major.UNCATEGORIZED
    }
}
