package com.animeh.app.data.repository

import com.animeh.app.data.repository.PageBatches.Page
import org.junit.Assert.assertEquals
import org.junit.Test

class PageBatchesTest {

    @Test
    fun `pages follow the server's reading order`() {
        val names = listOf("10.jpg", "2.jpg", "1b.jpg", "1.jpg", "kapak.jpg", "01_extra.jpg", "chapter-3.png")
        assertEquals(
            listOf("1.jpg", "01_extra.jpg", "1b.jpg", "2.jpg", "chapter-3.png", "10.jpg", "kapak.jpg"),
            names.sortedWith(PageBatches.ORDER),
        )
    }

    @Test
    fun `forty pages become groups under the file limit, in order`() {
        val pages = (40 downTo 1).map { Page("$it.jpg", 100_000) }
        val groups = PageBatches.split(pages, maxFiles = 19, maxBytes = 0)

        assertEquals(listOf(19, 19, 2), groups.map { it.size })
        assertEquals((1..40).map { "$it.jpg" }, groups.flatten().map { it.name })
    }

    @Test
    fun `groups also stay under the request size`() {
        val pages = (1..6).map { Page("$it.jpg", 3_000_000) }
        val groups = PageBatches.split(pages, maxFiles = 19, maxBytes = 7_000_000)

        assertEquals(listOf(2, 2, 2), groups.map { it.size })
    }

    @Test
    fun `a page bigger than a request goes alone rather than nowhere`() {
        val groups = PageBatches.split(listOf(Page("1.jpg", 9_000_000), Page("2.jpg", 10)), maxFiles = 19, maxBytes = 7_000_000)
        assertEquals(listOf(listOf("1.jpg"), listOf("2.jpg")), groups.map { group -> group.map { it.name } })
    }
}
