package me.sriharan.kino.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Your own link for a link item (C-14.13, Windows 0.6.0 `OwnLinks`): per screen and item, capped, dropped with the item. */
class OwnLinksTest {
    private fun link(n: Int) = OwnLink("https://mirror.example/$n.mkv", "$n.mkv", n.toLong())

    @Test fun keptPerScreenAndItem() {
        val links = OwnLinks().set("s1", "i1", link(1)).set("s2", "i1", link(2))
        assertEquals("1.mkv", links.get("s1", "i1")?.name)
        assertEquals("2.mkv", links.get("s2", "i1")?.name)
        assertNull(links.remove("s1", "i1").get("s1", "i1"))
        assertEquals(links, OwnLinks.fromJson(links.toJson()))
        assertEquals(OwnLinks(), OwnLinks.fromJson("not json"))
    }

    @Test fun itemsThatLeftThePlaylistTakeTheirLinkWithThem() {
        val links = OwnLinks().set("s1", "i1", link(1)).set("s1", "i2", link(2))
        assertEquals(setOf("i2"), links.keepOnly("s1", setOf("i2", "i3")).forScreen("s1").keys)
        assertEquals(emptyMap<String, OwnLink>(), links.keepOnly("s1", emptySet()).forScreen("s1"))
    }

    @Test fun theLeastRecentlyChangedGoFirst() {
        var links = OwnLinks()
        for (i in 1..OwnLinks.MAX_PER_SCREEN + 2) links = links.set("s", "i$i", link(i))
        assertEquals(OwnLinks.MAX_PER_SCREEN, links.forScreen("s").size)
        assertNull(links.get("s", "i1"))
        var screens = OwnLinks()
        for (i in 1..OwnLinks.MAX_SCREENS + 1) screens = screens.set("s$i", "i", link(i))
        assertEquals(OwnLinks.MAX_SCREENS, screens.screens.size)
        assertNull(screens.get("s1", "i"))
    }

    @Test fun texts() {
        assertEquals("Your own link for “Film.mkv”", OwnLinks.title("Film.mkv"))
        assertEquals("You play “a.mkv” for this item. Everyone stays on the same item.", OwnLinks.using("a.mkv"))
        assertEquals("Your link: a.mkv", OwnLinks.row("a.mkv"))
    }
}
