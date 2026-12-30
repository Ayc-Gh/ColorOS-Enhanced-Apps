package com.op.aod.enhance.data

import org.junit.Assert.*
import org.junit.Test

class AodConfigSyncTest {
    private class Memory(config: AodConfig? = null) : AodConfigSync.Storage {
        var values: Map<String, *> = config?.let(AodConfigCodec::encode) ?: emptyMap<String, Any>()
        var writable = true
        override fun read() = values
        override fun write(config: AodConfig): Boolean {
            if (!writable) return false
            values = values + AodConfigCodec.encode(config)
            return true
        }
    }
    private class Local(config: AodConfig = AodConfig(), pending: Boolean = false) : AodConfigSync.LocalStorage {
        var disk = AodConfigSync.Snapshot(config, pending)
        var memory = disk
        var writable = true
        var rejectConfirmation = false
        override fun read() = memory
        override fun write(snapshot: AodConfigSync.Snapshot): Boolean {
            memory = snapshot // Android publishes edits even when the subsequent disk write fails.
            if (!writable || (!snapshot.pending && rejectConfirmation)) return false
            disk = snapshot
            return true
        }
        fun restart(): Local = Local(disk.config, disk.pending)
    }
    private val custom = AodConfig(initDark = 123, blockSingleClick = false, aodDurationCustomMinutes = 17)

    @Test fun legacyPendingRequiresSavedConfigAndIsSupersededByNewTransaction() {
        val legacy = AodConfigCodec.encode(custom)
        assertEquals(AodConfigSync.Snapshot(custom, true), AodConfigSync.Snapshot.read(legacy) { true })
        assertFalse(AodConfigSync.Snapshot.read(emptyMap<String, Any>()) { true }.pending)
        assertFalse(AodConfigSync.Snapshot.read(mapOf("unrelated" to 2)) { true }.pending)
        for (pending in listOf(false, true)) {
            val values = legacy + (AodConfigSync.Snapshot.PENDING_KEY to pending)
            assertEquals(pending, AodConfigSync.Snapshot.read(values) { error("superseded marker") }.pending)
        }
    }

    @Test fun existingRemoteSurvivesDisconnectAndProcessRestart() {
        val local = Local()
        val sync = AodConfigSync(local)
        assertTrue(sync.bind(Memory(custom)))
        assertEquals(custom, sync.read { null })
        assertEquals(custom, AodConfigSync(local).read { null })
    }

    @Test fun offlineSingleEditPreservesOtherRemoteSettings() {
        val local = Local()
        val remote = Memory(custom)
        val sync = AodConfigSync(local)
        assertTrue(sync.bind(remote))
        val edited = sync.read { null }.copy(blockLowLightHide = false)
        assertTrue(sync.write(edited) { null })
        assertTrue(local.disk.pending)
        assertTrue(sync.bind(remote))
        assertEquals(edited, AodConfigCodec.decode(remote.values))
        assertFalse(local.disk.pending)
    }

    @Test fun failedRemoteCommitRetainsPendingEditForRetry() {
        val local = Local()
        val remote = Memory().apply { writable = false }
        val sync = AodConfigSync(local)
        assertTrue(sync.write(custom) { remote })
        assertTrue(local.disk.pending)
        assertFalse(sync.bind(remote))
        remote.writable = true
        assertTrue(sync.bind(remote))
        assertEquals(custom, AodConfigCodec.decode(remote.values))
        assertFalse(local.disk.pending)
    }

    @Test fun externalRemoteRefreshUpdatesDurableFallback() {
        val local = Local()
        val sync = AodConfigSync(local)
        assertEquals(custom, sync.read { Memory(custom) })
        assertEquals(custom, AodConfigSync(local).read { error("bridge disconnected") })
    }

    @Test fun failedLocalBackupDoesNotReportSuccessfulBind() {
        val local = Local().apply { writable = false }
        assertFalse(AodConfigSync(local).bind(Memory(custom)))
    }

    @Test fun emptyRemoteMigratesLocalConfiguration() {
        val remote = Memory()
        assertTrue(AodConfigSync(Local(custom)).bind(remote))
        assertEquals(custom, AodConfigCodec.decode(remote.values))
    }

    @Test fun unrelatedRemoteEntriesCannotEraseLocalChoicesBeforeMigration() {
        val remote = Memory().apply { values = mapOf("other" to 7) }
        val local = Local(custom)
        val sync = AodConfigSync(local)
        assertEquals(custom, sync.read { remote })
        assertEquals(custom, local.disk.config)
        assertTrue(sync.bind(remote))
        assertEquals(custom, AodConfigCodec.decode(remote.values))
        assertEquals(7, remote.values["other"])
        assertEquals(AodSyncState.SYNCED, sync.status.state)
    }

    @Test fun clearingRemoteRevokesSyncedUntilRetryRestoresTheLastBackup() {
        val remote = Memory(custom)
        val sync = AodConfigSync(Local())
        assertTrue(sync.bind(remote))
        remote.values = emptyMap<String, Any>()
        assertEquals(custom, sync.read { remote })
        assertEquals(AodSyncIssue.REMOTE, sync.status.issue)
        assertFalse(sync.status.hasPendingChanges)
        assertTrue(sync.bind(remote))
        assertEquals(custom, AodConfigCodec.decode(remote.values))
        assertEquals(AodSyncState.SYNCED, sync.status.state)
    }

    @Test fun retryWithEmptyRemoteKeepsTheLastReadEvenAfterBackupFailed() {
        val local = Local().apply { writable = false }
        val sync = AodConfigSync(local)
        assertFalse(sync.bind(Memory(custom)))
        local.writable = true
        val remote = Memory()
        assertTrue(sync.bind(remote))
        assertEquals(custom, AodConfigCodec.decode(remote.values))
        assertEquals(custom, local.restart().disk.config)
    }

    @Test fun evenOneKnownRemoteSettingStillTakesPrecedence() {
        val remote = Memory().apply { values = mapOf(AodConfigContract.KEY_INIT_DARK to 95, "other" to 2) }
        val sync = AodConfigSync(Local(custom))
        assertTrue(sync.bind(remote))
        assertEquals(AodConfig(initDark = 95), sync.current())
        assertEquals(2, remote.values.size)
    }

    @Test fun failedInitialMigrationIsRetriedEvenWhenRemoteCacheAlreadyContainsTheEdit() {
        val local = Local(custom)
        var frameworkWrites = 0
        val remote = object : AodConfigSync.Storage {
            var cached: Map<String, *> = emptyMap<String, Any>()
            override fun read() = cached
            override fun write(config: AodConfig): Boolean {
                cached = AodConfigCodec.encode(config)
                return ++frameworkWrites > 1
            }
        }
        val sync = AodConfigSync(local)
        assertFalse(sync.bind(remote))
        assertTrue(local.disk.pending)
        assertEquals(custom, sync.current())
        assertEquals(AodSyncIssue.REMOTE, sync.status.issue)

        val restarted = AodConfigSync(local.restart())
        assertTrue(restarted.bind(remote))
        assertEquals(2, frameworkWrites)
        assertEquals(AodSyncState.SYNCED, restarted.status.state)
        assertFalse(restarted.status.hasPendingChanges)
    }

    @Test fun malformedConfigIsSanitizedIdenticallyOnBothSides() {
        val values = mapOf<String, Any>(
            AodConfigContract.KEY_AOD_DURATION_CUSTOM_MINUTES to Int.MAX_VALUE,
            AodConfigContract.KEY_RUNNING_MULTIPLIER to Float.NaN,
            AodConfigContract.KEY_BLOCK_SINGLE_CLICK to "not a Boolean",
        )
        val parsed = AodConfigCodec.decode(values)
        assertEquals(AodConfigContract.MAX_AOD_DURATION_CUSTOM_MINUTES, parsed.aodDurationCustomMinutes)
        assertTrue(parsed.runningMultiplier.isFinite())
        assertEquals(parsed, AodConfigCodec.decode(AodConfigCodec.encode(parsed)))
    }

    @Test fun offlineWriteShowsPendingThenReconnectShowsSynced() {
        val local = Local()
        val sync = AodConfigSync(local)
        assertTrue(sync.write(custom) { null })
        assertEquals(AodSyncState.PENDING, sync.status.state)
        assertTrue(sync.status.hasPendingChanges)
        val remote = Memory()
        assertTrue(sync.bind(remote))
        assertEquals(AodSyncState.SYNCED, sync.status.state)
        assertFalse(sync.status.hasPendingChanges)
        assertEquals(custom, AodConfigCodec.decode(remote.values))
    }

    @Test fun onlineWriteRequiresSuccessfulRemoteCommitForSyncedStatus() {
        val sync = AodConfigSync(Local())
        val remote = Memory()
        assertTrue(sync.write(custom) { remote })
        assertEquals(AodSyncState.SYNCED, sync.status.state)
        assertEquals(custom, AodConfigCodec.decode(remote.values))
    }

    @Test fun remoteCommitFailureIsDistinctFromOfflineAndRetryPreservesEdit() {
        val sync = AodConfigSync(Local())
        val remote = Memory().apply { writable = false }
        assertTrue(sync.write(custom) { remote })
        assertEquals(AodSyncState.FAILED, sync.status.state)
        assertEquals(AodSyncIssue.REMOTE, sync.status.issue)
        assertEquals(custom, sync.read { remote })
        assertEquals(AodSyncState.FAILED, sync.status.state)
        remote.writable = true
        assertTrue(sync.bind(remote))
        assertEquals(AodSyncState.SYNCED, sync.status.state)
        assertEquals(custom, AodConfigCodec.decode(remote.values))
    }

    @Test fun disconnectRevokesSyncedStatusWithoutInventingAnUnsentEdit() {
        val sync = AodConfigSync(Local())
        assertTrue(sync.bind(Memory(custom)))
        sync.disconnected()
        assertEquals(AodSyncState.PENDING, sync.status.state)
        assertFalse(sync.status.hasPendingChanges)
        assertEquals(custom, sync.read { null })
    }

    @Test fun failedLocalSaveIsNotReportedAsAnOfflineSuccess() {
        val local = Local().apply { writable = false }
        val sync = AodConfigSync(local)
        assertFalse(sync.write(custom) { null })
        assertEquals(AodSyncIssue.LOCAL_SAVE, sync.status.issue)
        sync.disconnected()
        assertEquals(AodSyncState.FAILED, sync.status.state)
        assertNotEquals(custom, sync.read { null })
    }

    @Test fun failedLocalEditDoesNotOverwriteAnUnbackedRemoteAfterReconnect() {
        val local = Local().apply { writable = false }
        val remote = Memory(custom)
        val sync = AodConfigSync(local)
        assertFalse(sync.bind(remote))
        val edit = custom.copy(initDark = 234)
        assertFalse(sync.write(edit) { remote })
        assertEquals(edit, local.memory.config)
        assertFalse(sync.status.hasPendingChanges)
        assertEquals(custom, sync.read { null })
        local.writable = true
        assertTrue(sync.bind(remote))
        assertEquals(custom, AodConfigCodec.decode(remote.values))
        assertEquals(custom, AodConfigSync(local.restart()).read { null })
    }

    @Test fun failedEditKeepsPreviousDurableOfflineIntentAcrossRetryAndRestart() {
        for (restart in listOf(false, true)) {
            val local = Local()
            val sync = AodConfigSync(local)
            assertTrue(sync.write(custom) { null })
            local.writable = false
            assertFalse(sync.write(custom.copy(initDark = 234)) { null })
            assertTrue(sync.status.hasPendingChanges)
            assertEquals(custom, sync.read { null })
            local.writable = true
            val retry = if (restart) AodConfigSync(local.restart()) else sync
            val remote = Memory()
            assertTrue(retry.bind(remote))
            assertEquals(custom, AodConfigCodec.decode(remote.values))
        }
    }

    @Test fun failedConfirmationRemainsRetryableEvenAfterRemoteCommit() {
        val local = Local().apply { rejectConfirmation = true }
        val sync = AodConfigSync(local)
        val remote = Memory()
        assertTrue(sync.write(custom) { remote })
        assertEquals(AodSyncIssue.CONFIRMATION, sync.status.issue)
        assertEquals(AodSyncState.FAILED, sync.status.state)
        assertTrue(local.disk.pending)
        local.rejectConfirmation = false
        assertTrue(sync.bind(remote))
        assertEquals(AodSyncState.SYNCED, sync.status.state)
        assertFalse(local.disk.pending)
    }

    @Test fun remoteReadExceptionRetainsFallbackAndReportsFailureUntilRetry() {
        val sync = AodConfigSync(Local())
        assertTrue(sync.bind(Memory(custom)))
        assertEquals(custom, sync.read { error("bridge disconnected") })
        assertEquals(AodSyncState.FAILED, sync.status.state)
        assertEquals(AodSyncIssue.REMOTE, sync.status.issue)
        assertTrue(sync.bind(Memory(custom)))
        assertEquals(AodSyncState.SYNCED, sync.status.state)
    }
}
