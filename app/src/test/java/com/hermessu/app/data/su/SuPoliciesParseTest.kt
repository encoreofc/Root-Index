package com.hermessu.app.data.su

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuPoliciesParseTest {

    @Test
    fun readsOneRow() {
        val rows = SuPolicies.parse("uid=10123|policy=2|until=0|logging=1|notification=0\n")

        assertEquals(1, rows.size)
        val row = rows[0]
        assertEquals(10123, row.uid)
        assertTrue(row.allowed)
        assertEquals(0L, row.until)
        assertTrue(row.logging)
        assertFalse(row.notification)
    }

    @Test
    fun fieldOrderDoesNotMatter() {
        val rows = SuPolicies.parse("policy=1|notification=1|uid=2000|logging=0|until=1700000000")

        assertEquals(1, rows.size)
        assertEquals(2000, rows[0].uid)
        assertFalse(rows[0].allowed)
        assertEquals(1700000000L, rows[0].until)
        assertTrue(rows[0].notification)
    }

    @Test
    fun readsSeveralRowsAndSkipsJunk() {
        val text = """
            uid=10001|policy=2|until=0|logging=0|notification=0
            some warning from the daemon
            policy=2|until=0

            uid=10002|policy=1|until=0|logging=0|notification=0
        """.trimIndent()

        assertEquals(listOf(10001, 10002), SuPolicies.parse(text).map { it.uid })
    }

    @Test
    fun emptyOutputGivesEmptyList() {
        assertTrue(SuPolicies.parse("").isEmpty())
    }
}
