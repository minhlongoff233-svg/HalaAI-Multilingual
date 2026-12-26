package com.hala.multilingual.data

import com.hala.multilingual.data.remote.RemoteServer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteServerTest {
    @Test
    fun acceptsOnlyAppsScriptExecUrl() {
        assertTrue(RemoteServer.valid("https://script.google.com/macros/s/AKfy_c-b1/exec"))
        assertFalse(RemoteServer.valid("https://evil.example/macros/s/abc/exec"))
        assertFalse(RemoteServer.valid("http://script.google.com/macros/s/abc/exec"))
        assertFalse(RemoteServer.valid("https://script.google.com/macros/s/abc/dev"))
    }
}
