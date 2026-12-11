package uz.nukus.antiradar.service

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import uz.nukus.antiradar.data.RadarSettings

class PowerBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_POWER_CONNECTED && action != Intent.ACTION_BOOT_COMPLETED) return

        val settings = RadarSettings(context)
        if (!settings.autoStartOnPower) return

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
}
