package com.accessbridgeai
import com.accessbridgeai.data.ReminderTime
import org.junit.Assert.*
import org.junit.Test
class ReminderTimeTest {
    @Test fun convertsIndianLocalTimeWithoutChangingDateOrDose() {
        assertEquals("2026-12-09T03:00:00Z",ReminderTime.iso(ReminderTime.parseLocal("2026-12-09 08:30","Asia/Kolkata")))
    }
    @Test fun rejectsInvalidAndAmbiguousLocalTimes() {
        for(value in listOf("2026-02-31 08:30","2026-12-09 25:30","2026-12-09 08:30 trailing"))
            assertThrows(IllegalArgumentException::class.java){ReminderTime.parseLocal(value,"Asia/Kolkata")}
        assertThrows(IllegalArgumentException::class.java){ReminderTime.parseLocal("2026-11-01 01:30","America/New_York")}
        assertThrows(IllegalArgumentException::class.java){ReminderTime.parseLocal("2026-03-08 02:30","America/New_York")}
    }
}
