package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.service.AiDrawingApiService
import org.junit.Assert.*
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
    assertEquals("Course Player", appName)
  }

  @Test
  fun testParseStandardJsonResponse() {
    val jsonResponse = """
      {
        "text_response": "Hello world",
        "audio_base64": "YXVkaW9fZGF0YQ==",
        "action": {
          "type": "draw",
          "prompt": "cat",
          "job_id": "job123",
          "image_url": "data:image/png;base64,12345"
        }
      }
    """.trimIndent()

    val apiResponse = AiDrawingApiService.parseStreamOrJsonResponse(jsonResponse)
    assertNotNull(apiResponse)
    assertEquals("Hello world", apiResponse.textResponse)
    assertEquals("YXVkaW9fZGF0YQ==", apiResponse.audioBase64)
    assertNotNull(apiResponse.action)
    assertEquals("draw", apiResponse.action?.type)
    assertEquals("cat", apiResponse.action?.prompt)
    assertEquals("job123", apiResponse.action?.jobId)
    assertEquals("data:image/png;base64,12345", apiResponse.action?.imageUrl)
  }

  @Test
  fun testParseSseStreamResponse() {
    val sseResponse = """
      data: 哇
      
      data: ，
      
      data: 这
      
      data: 只
      
      data: 太空
      
      data: 猫
      
      data: {"action": {"type": "draw", "prompt": "太空猫", "job_id": "1209fcfa-fa53-47a2-9d8a-3239f923ba6b", "image_url": "data:image/png;base64,abcdefg"}}
    """.trimIndent()

    val apiResponse = AiDrawingApiService.parseStreamOrJsonResponse(sseResponse)
    assertNotNull(apiResponse)
    assertEquals("哇，这只太空猫", apiResponse.textResponse)
    assertNull(apiResponse.audioBase64)
    assertNotNull(apiResponse.action)
    assertEquals("draw", apiResponse.action?.type)
    assertEquals("太空猫", apiResponse.action?.prompt)
    assertEquals("1209fcfa-fa53-47a2-9d8a-3239f923ba6b", apiResponse.action?.jobId)
    assertEquals("data:image/png;base64,abcdefg", apiResponse.action?.imageUrl)
  }
}
