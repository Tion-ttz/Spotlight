package com.spotlight.app.trigger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HookDiagnosticsTest {
    @Test fun receiverIsOffByDefaultAndCanBeStoppedOrResetTwice() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val diagnostics = HookDiagnostics(context)
            try {
                assertFalse(diagnostics.snapshot.value.running)
                assertTrue(diagnostics.start())
                assertTrue(diagnostics.start())
                assertTrue(diagnostics.snapshot.value.running)
                diagnostics.stop()
                diagnostics.stop()
                assertFalse(diagnostics.snapshot.value.running)
                assertTrue(diagnostics.start())
                diagnostics.clear()
                assertFalse(diagnostics.snapshot.value.running)
            } finally {
                diagnostics.clear()
            }
        }
    }
}
