package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.CustomTimeUnit
import com.example.data.RetentionHelper
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Stan", appName)
  }

  @Test
  fun `verify CustomTimeUnit calculations and makeCustomKey`() {
    assertEquals(1_200_000L, CustomTimeUnit.MINUTES.toMillis(20))
    assertEquals(10_800_000L, CustomTimeUnit.HOURS.toMillis(3))
    assertEquals(5 * 86_400_000L, CustomTimeUnit.DAYS.toMillis(5))

    val key = RetentionHelper.makeCustomKey(20, CustomTimeUnit.MINUTES)
    assertEquals("CUSTOM_20_MINUTES", key)
    val parsedMs = RetentionHelper.parseCustomDurationMs(key)
    assertEquals(1_200_000L, parsedMs)
  }

  @Test
  fun `verify formatDuration formatting`() {
    assertEquals("20 Minutes", RetentionHelper.formatDuration(20 * 60 * 1000L))
    assertEquals("3 Hours", RetentionHelper.formatDuration(3 * 3600 * 1000L))
    assertEquals("5 Days", RetentionHelper.formatDuration(5 * 86400 * 1000L))
  }

  @Test
  fun `verify CustomTimeUnit fromLabel and PopupPreset deserialization`() {
    assertEquals(CustomTimeUnit.MINUTES, CustomTimeUnit.fromLabel("MINUTES"))
    assertEquals(CustomTimeUnit.HOURS, CustomTimeUnit.fromLabel("HOURS"))
    assertEquals(CustomTimeUnit.DAYS, CustomTimeUnit.fromLabel("DAYS"))
    assertEquals(CustomTimeUnit.WEEKS, CustomTimeUnit.fromLabel("WEEKS"))
    assertEquals(CustomTimeUnit.MONTHS, CustomTimeUnit.fromLabel("MONTHS"))

    assertEquals(CustomTimeUnit.MINUTES, CustomTimeUnit.fromLabel("Minutes"))
    assertEquals(CustomTimeUnit.HOURS, CustomTimeUnit.fromLabel("Hours"))
    assertEquals(CustomTimeUnit.DAYS, CustomTimeUnit.fromLabel("Days"))
    assertEquals(CustomTimeUnit.WEEKS, CustomTimeUnit.fromLabel("Weeks"))
    assertEquals(CustomTimeUnit.MONTHS, CustomTimeUnit.fromLabel("Months"))

    val p1 = com.example.data.PopupPreset.deserialize(1, "25_MINUTES", 10, CustomTimeUnit.MINUTES)
    assertEquals(25L, p1.amount)
    assertEquals(CustomTimeUnit.MINUTES, p1.unit)
    assertEquals("25 MIN", p1.buttonLabel)

    val p2 = com.example.data.PopupPreset.deserialize(2, "40_HOURS", 1, CustomTimeUnit.HOURS)
    assertEquals(40L, p2.amount)
    assertEquals(CustomTimeUnit.HOURS, p2.unit)
    assertEquals("40 HOURS", p2.buttonLabel)

    val p3 = com.example.data.PopupPreset.deserialize(3, "5_DAYS", 3, CustomTimeUnit.DAYS)
    assertEquals(5L, p3.amount)
    assertEquals(CustomTimeUnit.DAYS, p3.unit)
    assertEquals("5 DAYS", p3.buttonLabel)

    val p4 = com.example.data.PopupPreset.deserialize(4, "10_MONTHS", 14, CustomTimeUnit.DAYS)
    assertEquals(10L, p4.amount)
    assertEquals(CustomTimeUnit.MONTHS, p4.unit)
    assertEquals("10 MONTHS", p4.buttonLabel)
  }
}
