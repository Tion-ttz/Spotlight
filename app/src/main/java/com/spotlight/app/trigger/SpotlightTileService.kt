package com.spotlight.app.trigger

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.TileService
import android.widget.Toast
import com.spotlight.app.ui.SpotlightActivity

/** 锁屏时先由系统完成解锁，避免显示本机的应用列表。 */
class SpotlightTileService : TileService() {
    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { openSearch() } else openSearch()
    }

    private fun openSearch() {
        try {
            val intent = SpotlightActivity.intent(this)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pending = PendingIntent.getActivity(
                    this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                startActivityAndCollapse(pending)
            } else {
                // PendingIntent 重载直到 Android 14 才加入，旧版系统仅支持 Intent。
                @SuppressLint("StartActivityAndCollapseDeprecated")
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        } catch (_: RuntimeException) {
            Toast.makeText(this, "暂时无法打开 Spotlight", Toast.LENGTH_SHORT).show()
        }
    }
}
