package com.daemon.ghostnet

import android.app.Application
import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.launch
import com.facebook.react.PackageList
import com.facebook.react.ReactApplication
import com.facebook.react.ReactHost
import com.facebook.react.ReactNativeApplicationEntryPoint.loadReactNative
import com.facebook.react.defaults.DefaultReactHost.getDefaultReactHost

class MainApplication : Application(), ReactApplication {

  override val reactHost: ReactHost by lazy {
    getDefaultReactHost(
      context = applicationContext,
      packageList =
        PackageList(this).packages.apply {
          add(com.daemon.ghostnet.bridge.GhostNetPackage())
        },
    )
  }

  override fun onCreate() {
    super.onCreate()
    // Load persisted identity early (reads only; never creates keys). Restores state after process death.
    com.daemon.ghostnet.bridge.EngineHolder.get(this).start()
    com.daemon.ghostnet.bridge.AlertNotifier(this, com.daemon.ghostnet.bridge.EngineHolder.get(this)).start()
    val lifecycleHandler = Handler(Looper.getMainLooper())
    var startedActivities = 0
    val pauseNetwork = Runnable {
      val engine = com.daemon.ghostnet.bridge.EngineHolder.get(this)
      if (startedActivities == 0) { engine.foreground = false; if (!engine.backgroundActive) engine.scope.launch { engine.stopNetwork() } }
    }
    registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
      override fun onActivityStarted(activity: Activity) { startedActivities++; com.daemon.ghostnet.bridge.EngineHolder.get(this@MainApplication).foreground = true; lifecycleHandler.removeCallbacks(pauseNetwork) }
      override fun onActivityStopped(activity: Activity) { startedActivities = (startedActivities - 1).coerceAtLeast(0); if (startedActivities == 0) lifecycleHandler.postDelayed(pauseNetwork, 500) }
      override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
      override fun onActivityResumed(activity: Activity) = Unit
      override fun onActivityPaused(activity: Activity) = Unit
      override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
      override fun onActivityDestroyed(activity: Activity) = Unit
    })
    val scheduler = getSystemService(android.app.job.JobScheduler::class.java)
    if (scheduler.getPendingJob(7411) == null) scheduler.schedule(android.app.job.JobInfo.Builder(7411, android.content.ComponentName(this, com.daemon.ghostnet.bridge.GhostNetCleanupJob::class.java)).setPeriodic(15 * 60 * 1000L).setRequiresBatteryNotLow(true).build())
    loadReactNative(this)
  }
}
