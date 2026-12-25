package com.clipsaver.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarouselExtractorTest {

    @Test
    fun parseTikTokRehydrationJson_extractsSlidesAuthorTitleAndAudio() {
        val sampleJson = """
            {
              "__DEFAULT_SCOPE__": {
                "webapp.video-detail": {
                  "itemInfo": {
                    "itemStruct": {
                      "desc": "Atardecer en la playa #fotos",
                      "author": {
                        "uniqueId": "usuario_demo",
                        "nickname": "Usuario Demo"
                      },
                      "music": {
                        "playUrl": "https://cdn.tiktok.com/audio/song.mp3"
                      },
                      "imagePost": {
                        "images": [
                          {
                            "imageURL": {
                              "urlList": [
                                "http://insecure.example.com/bad.jpg",
                                "https://cdn.tiktok.com/img/slide1.heic",
                                "https://cdn.tiktok.com/img/slide1.jpeg"
                              ]
                            }
                          },
                          {
                            "imageURL": {
                              "urlList": [
                                "https://cdn.tiktok.com/img/slide1.jpeg"
                              ]
                            }
                          },
                          {
                            "imageURL": {
                              "urlList": [
                                "https://cdn.tiktok.com/img/slide2.webp"
                              ]
                            }
                          }
                        ]
                      }
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val result = CarouselExtractor.parseTikTokRehydrationJson(
            "https://www.tiktok.com/@usuario_demo/photo/123456",
            sampleJson
        )

        assertNotNull(result)
        assertEquals("Atardecer en la playa #fotos", result?.title)
        assertEquals("usuario_demo", result?.author)
        assertEquals("https://cdn.tiktok.com/audio/song.mp3", result?.audioUrl)
        assertTrue(result?.canTryYtDlpAudio == true)
        assertEquals(2, result?.slides?.size)
        assertEquals("https://cdn.tiktok.com/img/slide1.jpeg", result?.slides?.get(0)?.imageUrl)
        assertEquals("https://cdn.tiktok.com/img/slide2.webp", result?.slides?.get(1)?.imageUrl)
    }

    @Test
    fun parseTikTokRehydrationJson_returnsNullWithoutImagePost() {
        val videoOnly = """
            {
              "__DEFAULT_SCOPE__": {
                "webapp.video-detail": {
                  "itemInfo": {
                    "itemStruct": {
                      "desc": "Solo video"
                    }
                  }
                }
              }
            }
        """.trimIndent()

        assertNull(
            CarouselExtractor.parseTikTokRehydrationJson(
                "https://www.tiktok.com/@user/video/999",
                videoOnly
            )
        )
    }
}
