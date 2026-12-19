package com.example

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.ui.components.ScreenshotCard
import com.example.ui.theme.StanTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel8, sdk = [34])
class GreetingScreenshotTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun stan_card_screenshot() {
    val sampleRecord = ScreenshotRecord(
      id = 1,
      mediaStoreUri = "content://media/external/images/media/1",
      displayName = "Screenshot_20260919-2210.png",
      mimeType = "image/png",
      sizeBytes = 1024 * 512,
      status = ScreenshotStatus.SCHEDULED,
      retentionType = RetentionType.TEN_MIN.name,
      scheduledDeletionAt = System.currentTimeMillis() + 600000L
    )

    composeTestRule.setContent {
      StanTheme {
        ScreenshotCard(
          record = sampleRecord,
          onChangeRetention = {},
          onDeleteNow = {},
          onKeep = {}
        )
      }
    }

    composeTestRule.onRoot().captureRoboImage(filePath = "src/test/screenshots/stan_card.png")
  }
}

