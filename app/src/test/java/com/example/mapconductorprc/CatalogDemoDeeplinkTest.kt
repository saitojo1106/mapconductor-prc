package com.example.mapconductorprc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogDemoDeeplinkTest {

    @Test
    fun knownDemoIdSelectsThatDemo() {
        assertEquals("hello-map", resolveInitialDemoId("hello-map"))
        assertEquals("lora-mesh-map", resolveInitialDemoId("lora-mesh-map"))
    }

    @Test
    fun unknownOrMissingDemoIdFallsBackToCatalog() {
        assertNull(resolveInitialDemoId("no-such-demo"))
        assertNull(resolveInitialDemoId(null))
        assertNull(resolveInitialDemoId(""))
    }

    @Test
    fun everyRegisteredDemoIdIsUniqueAndResolvable() {
        val ids = demoIds()

        assertTrue(ids.size >= 37)
        assertEquals(ids.size, ids.toSet().size)
        ids.forEach { assertEquals(it, resolveInitialDemoId(it)) }
    }
}
