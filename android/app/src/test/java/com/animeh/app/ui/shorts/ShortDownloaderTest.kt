package com.animeh.app.ui.shorts

import com.animeh.app.data.repository.fileNameFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ShortDownloaderTest {

    @Test
    fun fileNameFor() {
        assertEquals("animeh-abc-1.mp4", fileNameFor("abc-1"))
        val sneaky = fileNameFor("../a/b\\c")
        assertFalse(sneaky.contains('/'))
        assertFalse(sneaky.contains('\\'))
        assertEquals("animeh-video.mp4", fileNameFor(""))
    }
}
