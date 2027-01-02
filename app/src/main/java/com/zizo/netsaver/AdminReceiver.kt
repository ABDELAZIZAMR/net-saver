package com.zizo.netsaver

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/** Device Admin: Android then refuses to uninstall the app until the admin
 *  is deactivated first in Settings. It cannot stop a determined owner. */
class AdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(c: Context, intent: Intent) {
        SaverVpnService.logEvent("🛡 حماية حذف التطبيق اتفعّلت")
    }
    override fun onDisableRequested(c: Context, intent: Intent): CharSequence =
        "إلغاء الحماية هيسمح بحذف تطبيق ترشيد النت وإيقاف التحكم في استهلاك البيت."
}
