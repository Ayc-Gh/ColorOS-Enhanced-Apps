package com.op.aod.enhance.data

/** Per-process in-memory evidence, queried on demand; never polls the host. */
internal class HookStatusRegistry {
    data class Status(val name: String, val paths: Map<String, String>, val hits: Set<String>, val failures: Set<String>, val skipped: Set<String>) {
        val state: String get() = when { paths.isEmpty() -> "unavailable"; failures.isNotEmpty() -> "failed"; else -> "loaded" }
    }
    private class Entry {
        val paths = linkedMapOf<String, String>()
        val hits = linkedSetOf<String>()
        val failures = linkedSetOf<String>()
        val skipped = linkedSetOf<String>()
    }
    private val entries = linkedMapOf<String, Entry>()
    private val sealed=hashSetOf<String>()
    private var installationClaimed = false

    /** All feature handlers share this process-local registry. A later package-ready
     * callback must not append lookup failures to an already working installation. */
    @Synchronized fun claimInstallation(): Boolean {
        if (installationClaimed) return false
        installationClaimed = true
        return true
    }
    @Synchronized fun seal(name:String){sealed.add(name)}
    @Synchronized fun ready(name:String)=name in sealed&&entries[name]?.let{it.paths.isNotEmpty()&&it.failures.isEmpty()}==true
    @Synchronized fun begin(name: String) { entries.getOrPut(name) { Entry() } }
    @Synchronized fun registered(name: String, id: String, path: String) { entries.getOrPut(name) { Entry() }.paths[id] = path }
    @Synchronized fun hit(name: String, id: String) { entries.getOrPut(name) { Entry() }.hits.add(id) }
    @Synchronized fun failed(name: String, detail: String) { entries.getOrPut(name) { Entry() }.failures.add(detail.take(300)) }
    @Synchronized fun skipped(name: String, detail: String) { entries.getOrPut(name) { Entry() }.skipped.add(detail.take(300)) }
    @Synchronized fun snapshot(): List<Status> = entries.map { (name, e) -> Status(name, e.paths.toMap(), e.hits.toSet(), e.failures.toSet(), e.skipped.toSet()) }
}
