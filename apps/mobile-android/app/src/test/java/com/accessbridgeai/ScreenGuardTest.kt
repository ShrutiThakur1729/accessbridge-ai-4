package com.accessbridgeai
import org.junit.Test
import org.junit.Assert.*
class ScreenGuardTest {
    @Test fun allowsCurrentSnapshotOnly() {
        assertTrue(ScreenGuard.permits("a","a",3,3,200,"app","app"))
        assertFalse(ScreenGuard.permits("a","a",4,3,200,"app","app"))
        assertFalse(ScreenGuard.permits("a","b",3,3,200,"app","app"))
        assertFalse(ScreenGuard.permits("a","a",3,3,30001,"app","app"))
        assertFalse(ScreenGuard.permits("a","a",3,3,200,"app","other"))
        assertFalse(ScreenGuard.permits("","",3,3,200,"app","app"))
    }
}
