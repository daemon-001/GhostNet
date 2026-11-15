package com.daemon.ghostnet.core.log

import android.util.Log

/** Writes already-redacted [GhostLog] lines to logcat. Only [GhostLog] may use this. */
public class AndroidLogSink : LogSink {
    override fun write(priority: Int, tag: String, message: String) {
        Log.println(priority, tag, message)
    }
}
