package com.op.aod.enhance.data

/** Serialized by the Android store. No Android dependency, so retry paths are testable. */
internal class AodConfigSync(private val local: LocalStorage) {
    interface Storage {
        fun read(): Map<String, *>
        fun write(config: AodConfig): Boolean
    }

    data class Snapshot(val config: AodConfig, val pending: Boolean) {
        companion object {
            const val PENDING_KEY = "pending_remote_delivery"
            private val configKeys = AodConfigCodec.encode(AodConfig()).keys

            fun hasSettings(values: Map<String, *>) = configKeys.any(values::containsKey)

            fun read(values: Map<String, *>, legacyPending: () -> Boolean): Snapshot {
                val config = AodConfigCodec.decode(values)
                val pending = values[PENDING_KEY] as? Boolean
                    ?: (hasSettings(values) && legacyPending())
                return Snapshot(config, pending)
            }
        }
    }

    interface LocalStorage {
        fun read(): Snapshot
        fun write(snapshot: Snapshot): Boolean
    }

    // SharedPreferences exposes edits in memory before commit() reports a disk failure.
    // Advance this snapshot only after the transaction has actually been acknowledged.
    private var durable = local.read()
    private var cached = durable.config
    var status = AodSyncStatus(hasPendingChanges = durable.pending)
        private set

    private fun persist(config: AodConfig, pending: Boolean, issue: AodSyncIssue): Boolean {
        val next = Snapshot(config, pending)
        if (!runCatching { local.write(next) }.getOrDefault(false)) return fail(issue)
        durable = next
        return true
    }

    private fun fail(issue: AodSyncIssue): Boolean {
        status = AodSyncStatus(AodSyncState.FAILED, issue, durable.pending)
        return false
    }

    fun disconnected() {
        if (status.issue != AodSyncIssue.LOCAL_SAVE) {
            status = AodSyncStatus(hasPendingChanges = durable.pending)
        }
    }

    private fun deliver(remote: Storage): Boolean {
        if (!runCatching { remote.write(durable.config) }.getOrDefault(false)) return fail(AodSyncIssue.REMOTE)
        return persist(durable.config, false, AodSyncIssue.CONFIRMATION)
    }

    fun bind(remote: Storage): Boolean {
        val values = runCatching { remote.read() }.getOrElse { return fail(AodSyncIssue.REMOTE) }
        if (!durable.pending && !Snapshot.hasSettings(values)) {
            // libxposed publishes changes to its read cache before the binder
            // commit returns. A failed first migration must survive a retry.
            // A previous backup failure can leave the last remote read newer than disk.
            if (!persist(cached, true, AodSyncIssue.LOCAL_BACKUP)) return false
        }
        if (durable.pending) {
            if (!deliver(remote)) return false
            cached = durable.config
        } else {
            cached = AodConfigCodec.decode(values)
            if (!persist(cached, false, AodSyncIssue.LOCAL_BACKUP)) return false
        }
        status = AodSyncStatus(AodSyncState.SYNCED)
        return true
    }

    fun current(): AodConfig = if (durable.pending) durable.config else cached

    fun read(remote: () -> Storage?): AodConfig {
        if (durable.pending) return durable.config
        val storage = runCatching { remote() }.getOrElse { fail(AodSyncIssue.REMOTE); return cached }
        if (storage == null) {
            disconnected()
            return cached
        }
        val values = runCatching { storage.read() }.getOrElse { fail(AodSyncIssue.REMOTE); return cached }
        // Only bind() migrates. A previously synced group can disappear while connected.
        if (!Snapshot.hasSettings(values)) {
            if (status.state == AodSyncState.SYNCED) fail(AodSyncIssue.REMOTE)
            return cached
        }
        cached = AodConfigCodec.decode(values)
        if (cached != durable.config && !persist(cached, false, AodSyncIssue.LOCAL_BACKUP)) return cached
        if (status.state != AodSyncState.FAILED) status = AodSyncStatus(AodSyncState.SYNCED)
        return cached
    }

    /** True means durable locally; check status separately for remote delivery. */
    fun write(config: AodConfig, remote: () -> Storage?): Boolean {
        val safe = AodConfigCodec.sanitize(config)
        if (!persist(safe, true, AodSyncIssue.LOCAL_SAVE)) return false
        cached = safe
        status = AodSyncStatus(hasPendingChanges = true)
        val storage = runCatching { remote() }.getOrElse {
            fail(AodSyncIssue.REMOTE)
            return true
        } ?: return true
        if (deliver(storage)) status = AodSyncStatus(AodSyncState.SYNCED)
        return true
    }
}
