package com.op.aod.enhance.data

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Test

class LegacyRequestTest {
    @Test fun legacyBroadcastRequiresSuccessfulSynchronousCommit() {
        for (success in listOf(false, true)) {
            val calls = mutableListOf<String>()
            val editor = Proxy.newProxyInstance(
                javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)
            ) { instance, method, args ->
                calls += method.name
                when (method.name) {
                    "putString" -> {
                        assertEquals(RuntimeProtocol.NONCE, args[0])
                        assertEquals("unit-test-value", args[1])
                        instance
                    }
                    "commit" -> success
                    else -> error("Unexpected edit call ${method.name}")
                }
            } as SharedPreferences.Editor
            val prefs = Proxy.newProxyInstance(
                javaClass.classLoader, arrayOf(SharedPreferences::class.java)
            ) { _, method, _ ->
                assertEquals("edit", method.name)
                editor
            } as SharedPreferences
            assertEquals(success, storeLegacyRequest(prefs, "unit-test-value"))
            assertEquals(listOf("putString", "commit"), calls)
        }
    }
}
