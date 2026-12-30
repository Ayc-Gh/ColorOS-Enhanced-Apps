// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import org.junit.Assert.*
import org.junit.Test

class KeyboardSelectionTest {
    private val a = "test.alpha"
    private val b = "test.beta"
    private val ids = setOf("$a:12001", "$b:12002")
    private val selected = setOf(a, b)
    private fun save(visible: Map<String, Int>, draft: Set<String> = selected, previous: Set<String> = ids) =
        KeyboardSelection.identities(draft, selected, previous, visible)

    @Test fun remotePreferencesUseIndependentFrameworkCollections() {
        for (values in listOf(setOf(a), selected, save(emptyMap()), save(mapOf(a to 12001), setOf(a)))) {
            val copy = KeyboardSelection.remoteCopy(values)
            assertEquals(java.util.HashSet::class.java, copy.javaClass)
            assertEquals(values, copy)
            copy.clear()
            assertTrue(values.isNotEmpty())
        }
    }

    @Test fun serializedEditorMapCanBeReadWithoutTheModuleClassLoader() {
        for (draft in listOf(setOf(a), selected)) {
            val entries = save(mapOf(a to 12001, b to 12002), draft)
            val editor = hashMapOf(
                Config.KEYBOARD_BLUR_PACKAGES to KeyboardSelection.remoteCopy(draft),
                Config.KEYBOARD_BLUR_IDENTITIES to KeyboardSelection.remoteCopy(entries)
            )
            val output = java.io.ByteArrayOutputStream()
            java.io.ObjectOutputStream(output).use { it.writeObject(editor) }
            val input = object : java.io.ObjectInputStream(output.toByteArray().inputStream()) {
                override fun resolveClass(desc: java.io.ObjectStreamClass): Class<*> =
                    Class.forName(desc.name, false, null)
            }
            assertEquals(editor, input.use { it.readObject() })
        }
    }

    @Test fun incompleteLauncherListDoesNotTruncateTheOriginalIdentities() {
        assertEquals(ids, save(emptyMap()))
        assertEquals(ids, save(mapOf(a to 12001)))
        assertEquals(ids + "test.more:12003", save(mapOf("test.more" to 12003), selected + "test.more"))
    }

    @Test fun removingAHiddenPackageRemovesOnlyItsOwnIdentity() {
        assertEquals(setOf("$b:12002"), save(emptyMap(), setOf(b)))
        assertEquals(emptySet<String>(), save(emptyMap(), emptySet()))
    }

    @Test fun onlyVisibleChoicesObtainNewIdentities() {
        assertEquals(setOf("$a:12001"), save(mapOf(a to 12001), previous = emptySet()))
        assertEquals(ids, save(emptyMap(), selected + "unseen.pkg", ids + "unseen.pkg:33333"))
    }

    @Test fun reinstallUpdatesExactlyTheSelectedVisiblePackage() {
        assertTrue(KeyboardSelection.needsRefresh(a, 15000, ids))
        assertFalse(KeyboardSelection.needsRefresh(b, 12002, ids))
        val updated = save(mapOf(a to 15000))
        assertEquals(setOf("$a:15000", "$b:12002"), updated)
        assertEquals(updated, save(mapOf(a to 15000), previous = updated))
        assertTrue(KeyboardBlurPolicy.matchesBoundApp(a, 15000, updated))
        assertFalse(KeyboardBlurPolicy.matchesBoundApp(a, 12001, updated))
    }
}
