// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

/** A missing launcher result does not mean the user removed the app. */
internal object KeyboardSelection {
    // The framework receives the editor's map in another process without the
    // module's Kotlin class loader. A one-element set must travel the same way
    // as a larger selection. Never send a Kotlin builder or collection wrapper.
    fun remoteCopy(values: Set<String>): HashSet<String> = HashSet(values)

    fun identities(selected: Set<String>, initial: Set<String>, previous: Set<String>,
                   launchers: Map<String, Int>): Set<String> = buildSet {
        for (entry in previous) {
            val name = entry.substringBefore(':')
            if (name in initial && name in selected && name !in launchers) add(entry)
        }
        for (name in selected) {
            val uid = launchers[name] ?: continue
            add(KeyboardBlurPolicy.launcherIdentity(name, uid))
        }
    }

    fun needsRefresh(name: String, uid: Int, previous: Set<String>) =
        KeyboardBlurPolicy.launcherIdentity(name, uid) !in previous
}
