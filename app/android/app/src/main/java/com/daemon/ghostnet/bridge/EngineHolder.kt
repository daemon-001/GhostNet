package com.daemon.ghostnet.bridge

import android.content.Context
import com.daemon.ghostnet.core.GhostNetEngine

/** One engine per process. The bridge module may be re-created (e.g. JS reload); the engine is not. */
object EngineHolder {
    @Volatile private var instance: GhostNetEngine? = null

    fun get(context: Context): GhostNetEngine =
        instance ?: synchronized(this) {
            instance ?: GhostNetEngine.create(context.applicationContext).also { instance = it }
        }
}
