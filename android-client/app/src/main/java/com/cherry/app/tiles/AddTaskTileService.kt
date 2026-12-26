package com.cherry.app.tiles

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import com.cherry.app.ui.overlay.QuickAddOverlayActivity

class AddTaskTileService : TileService() {
    override fun onClick() {
        super.onClick()
        launchOverlay("task")
    }

    private fun launchOverlay(mode: String) {
        val intent = Intent(this, QuickAddOverlayActivity::class.java).apply {
            putExtra(QuickAddOverlayActivity.EXTRA_MODE, mode)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pi = PendingIntent.getActivity(
            this,
            1001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
