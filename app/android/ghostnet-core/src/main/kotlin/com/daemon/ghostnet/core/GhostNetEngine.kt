package com.daemon.ghostnet.core

import android.content.Context
import androidx.room.Room
import com.daemon.ghostnet.core.identity.IdentityRepository
import com.daemon.ghostnet.core.identity.TinkIdentityKeyProvider
import com.daemon.ghostnet.core.log.AndroidLogSink
import com.daemon.ghostnet.core.log.GhostLog
import com.daemon.ghostnet.core.storage.GhostDatabase
import com.daemon.ghostnet.core.storage.RoomDeviceProfileStore
import com.daemon.ghostnet.core.peers.DiscoveryTransport
import com.daemon.ghostnet.core.transport.ble.BleDiscovery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Process-wide engine facade. Holds identity, foreground discovery, and the database.
 * Create exactly one per process (see the bridge's EngineHolder).
 */
public class GhostNetEngine private constructor(
    public val identity: IdentityRepository,
    /** Redacting logger for engine and bridge code. */
    public val log: GhostLog,
    /** Engine-owned scope: work started here survives JS reloads and bridge re-creation. */
    public val scope: CoroutineScope,
    public val discovery: DiscoveryTransport,
) {
    /** Starts loading persisted state. Returns immediately; observe [IdentityRepository.state]. */
    public fun start() {
        scope.launch { identity.ensureLoaded() }
    }

    public companion object {
        public fun create(context: Context): GhostNetEngine {
            val app = context.applicationContext
            val log = GhostLog(AndroidLogSink())
            val database = Room.databaseBuilder(app, GhostDatabase::class.java, GhostDatabase.FILE_NAME).build()
            val repository = IdentityRepository(
                keys = TinkIdentityKeyProvider(app.noBackupFilesDir),
                store = RoomDeviceProfileStore(database.deviceProfileDao()),
                clock = System::currentTimeMillis,
                newDeviceId = { UUID.randomUUID().toString() },
                ioDispatcher = Dispatchers.IO,
                log = log,
            )
            return GhostNetEngine(repository, log, CoroutineScope(SupervisorJob() + Dispatchers.Default), BleDiscovery(app))
        }
    }
}
