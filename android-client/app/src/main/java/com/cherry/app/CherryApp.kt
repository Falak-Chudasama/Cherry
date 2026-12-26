package com.cherry.app

import android.app.Application
import android.content.Context
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.memory.MemoryCache
import com.cherry.app.data.CherryRepository
import com.cherry.app.data.local.CherryDatabase
import com.cherry.app.data.local.PreferencesStore
import com.cherry.app.data.remote.SyncClient
import com.cherry.app.domain.LocalRatingEngine
import com.cherry.app.media.SoundEffects
import com.cherry.app.reminders.ReminderScheduler
import com.cherry.app.sync.SyncWorker
import com.cherry.app.widgets.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class CherryGraph(context: Context) {
    val db: CherryDatabase = CherryDatabase.get(context)
    val prefs: PreferencesStore = PreferencesStore(context)
    val syncClient: SyncClient = SyncClient()
    val ratingEngine: LocalRatingEngine = LocalRatingEngine(db)
    val sfx: SoundEffects = SoundEffects(context, prefs)
    val repository: CherryRepository = CherryRepository(
        context = context.applicationContext,
        db = db,
        prefs = prefs,
        syncClient = syncClient,
        ratingEngine = ratingEngine,
    ).also { repo ->
        repo.setWidgetRefreshHook {
            WidgetUpdater.refreshAll(context.applicationContext)
        }
    }
}

class CherryApp : Application(), ImageLoaderFactory {
    lateinit var graph: CherryGraph
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        graph = CherryGraph(this)
        ReminderScheduler.ensureChannels(this)
        SyncWorker.schedulePeriodic(this)

        appScope.launch {
            graph.repository.purgeExpiredPeriodReminders()
            graph.repository.recordAppOpenToday()
            // Best-effort quick sync on cold start
            graph.repository.syncNow()
        }
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.20)
                    .build()
            }
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .allowHardware(true)
            .crossfade(false)
            .build()
}
