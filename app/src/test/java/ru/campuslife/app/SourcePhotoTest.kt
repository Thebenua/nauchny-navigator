package ru.campuslife.app

import android.graphics.Bitmap
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SourcePhotoTest {
    @Test fun ordinaryPhotoDecodesWithoutDivisionByZero() {
        val source = Bitmap.createBitmap(200, 150, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream().also { source.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val result = decodeSourceImage(bytes)
        assertNotNull(result)
        assertEquals(200, result!!.width)
        assertEquals(150, result.height)
    }
}
