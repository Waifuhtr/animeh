package com.animeh.app.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

/**
 * A page as tall as the one that would not open (720 × 21815), served,
 * opened from the cache and decoded slice by slice with the real decoder.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class TiledPageTest {

    @Test
    fun `a 21815 pixel strip decodes in slices with the right colours`() = runBlocking {
        val width = 720
        val height = 21815
        val strip = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
        val canvas = Canvas(strip)
        canvas.drawColor(Color.WHITE)
        // A red band near the bottom, to prove the last slice is the bottom.
        canvas.drawRect(0f, 21000f, width.toFloat(), 21500f, Paint().apply { color = Color.RED })
        val jpeg = ByteArrayOutputStream().also { strip.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
        strip.recycle()

        val server = MockWebServer()
        server.enqueue(MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(jpeg)))
        server.start()

        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        // Robolectric has no BitmapRegionDecoder, so this exercises the
        // software way; a phone takes the region decoder first.
        val source = Source.open(context, server.url("/manga/bolum-0001/002.jpg").toString(), targetWidth = 1080)

        assertEquals(width, source.width)
        assertEquals(height, source.height)

        val plan = TilePlan.plan(source.width, source.height, targetWidth = 1080)
        val last = plan.tiles.last { it.top <= 21200 && it.bottom > 21200 }
        val slice = source.decode(Rect(0, last.top, width, last.bottom), plan.sampleSize)

        assertEquals(width, slice.width)
        assertEquals(last.height, slice.height)
        // Every slice of the page comes out, top to bottom, at its own height.
        plan.tiles.forEach { tile ->
            assertEquals(tile.height, source.decode(Rect(0, tile.top, width, tile.bottom), plan.sampleSize).height)
        }
        val pixel = slice.getPixel(10, 21200 - last.top)
        // JPEG is lossy: red, give or take.
        assertEquals(true, Color.red(pixel) > 200 && Color.green(pixel) < 60 && Color.blue(pixel) < 60)

        source.close()
        server.shutdown()
    }
}
