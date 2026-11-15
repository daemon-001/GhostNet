package com.daemon.ghostnet

import android.app.Application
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
    loadReactNative(this)
  }
}
