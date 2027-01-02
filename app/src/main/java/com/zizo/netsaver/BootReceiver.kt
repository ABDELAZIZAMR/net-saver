package com.zizo.netsaver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        // Restart control after reboot only if the user left it on and
        // VPN consent was already granted. Never resurrect a control
        // the user deliberately stopped.
        if (Prefs.controlWanted(c) && Prefs.controlled(c).isNotEmpty() &&
            VpnService.prepare(c) == null) {
            try {
                c.startServiceCompat(
                    Intent(c, SaverVpnService::class.java).setAction(SaverVpnService.ACTION_START))
            } catch (e: Exception) { }
        }
        if ((Prefs.familyEnabled(c) || Prefs.cloudEnabled(c)) && Prefs.familyCode(c).isNotEmpty()) {
            try {
                c.startServiceCompat(
                    Intent(c, FamilySyncService::class.java).setAction(FamilySyncService.ACTION_START))
            } catch (e: Exception) { }
        }
    }
}
