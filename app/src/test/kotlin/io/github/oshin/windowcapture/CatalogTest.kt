// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import org.junit.Assert.*
import org.junit.Test

class CatalogTest {
    @Test fun eightCategoriesAreUniqueAndOrdered() {
        assertEquals(listOf(4, 2, 2), Page.groups.map { it.size })
        val home = Page.groups.flatten()
        assertEquals(listOf("分屏与小窗", "截图与录屏", "息屏显示", "隔空手势",
            "小布记忆", "小布输入法", "联网管理", "声音分轨"), home.map { it.title })
        assertEquals(home.toSet(), Item.entries.map { it.page.parent ?: it.page }.toSet())
        assertEquals(listOf(Page.APPEARANCE, Page.PRIORITY, Page.EDGE),
            Page.entries.filter { it.parent == Page.WINDOWS })
    }

    @Test fun exactMatchesAreNotDuplicated() {
        Page.entries.forEach { page ->
            val result = Catalog.search(page.title)
            assertEquals(page, result.first().page)
            assertEquals(1, result.count { it.title == page.title })
        }
        Item.entries.filterNot { it.title == it.page.title }.forEach { item ->
            val result = Catalog.search(item.title).first()
            assertEquals(item, result.item)
            assertEquals(item.page, result.page)
        }
    }

    @Test fun searchUsesAliasesAndCorrectDestinations() {
        assertEquals(Page.BRIGHTNESS, Catalog.search(" 熄屏 亮度 ").first().page)
        assertEquals(Page.BRIGHTNESS, Catalog.search("亮度").first().page)
        assertEquals(5, Catalog.search("亮度").size)
        assertTrue(Catalog.search("Aod").any { it.item == Item.DURATION })
        assertTrue(Catalog.search("Wi-Fi").any { it.item == Item.NET })
        assertTrue(Catalog.search("lsposed").any { it.page == Page.STATUS })
        assertEquals(Item.APPS, Catalog.search("模糊应用").first().item)
        assertEquals(Item.BILL, Catalog.search("微信 账单").first().item)
        assertTrue(Catalog.search(" \t ").isEmpty())
        assertTrue(Catalog.search("no-such-setting").isEmpty())
    }
}
