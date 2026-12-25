package io.github.antigravityisland.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootShellTest {

    @Test
    fun detectsRootIdOutput() {
        assertTrue(RootShell.isRootIdOutput("uid=0(root) gid=0(root) groups=0(root)"))
        assertFalse(RootShell.isRootIdOutput("uid=10234(u0_a234)"))
        assertFalse(RootShell.isRootIdOutput(""))
    }

    @Test
    fun buildsSafeRestartSystemUiCommand() {
        val cmd = RootShell.buildRestartSystemUiCommand()
        assertTrue(cmd.contains("pidof com.android.systemui"))
        assertTrue(cmd.contains("kill -9"))
    }

    @Test
    fun buildsValidatedForceStopCommand() {
        assertEquals(
            "am force-stop com.google.android.apps.antigravity",
            RootShell.buildForceStopCommand(Constants.ANTIGRAVITY_PKG),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnsafePackageName() {
        RootShell.buildForceStopCommand("com.example; rm -rf /")
    }
}
