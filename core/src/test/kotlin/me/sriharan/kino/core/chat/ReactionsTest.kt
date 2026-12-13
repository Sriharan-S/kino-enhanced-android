package me.sriharan.kino.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The quick bar, its counts, the picker's list and search, skin tones and the one-emoji rule (wiki §6). */
class ReactionsTest {
    private val legacy = Reactions.LEGACY

    @Test fun aNewProfileSeesTheLegacyEight() {
        assertEquals(legacy, Reactions.quickBar(emptyMap(), anyEmoji = true))
    }

    @Test fun mostUsedFirstThenMostRecentThenTheString() {
        val uses = mapOf(
            "🦄" to ReactionUse(3, 100),
            "🍕" to ReactionUse(5, 50),
            "🔥" to ReactionUse(3, 200), // same count as 🦄, used later: first
            "🐱" to ReactionUse(1, 10),
            "🐶" to ReactionUse(1, 10), // a full tie: by the string
        )
        val bar = Reactions.quickBar(uses, anyEmoji = true)
        assertEquals(listOf("🍕", "🔥", "🦄", "🐱", "🐶", "👍", "❤️", "😂"), bar)
        assertEquals(8, bar.size)
    }

    @Test fun withoutTheFeatureOnlyLegacyEmojiCount() {
        val uses = mapOf("🦄" to ReactionUse(9, 1), "🎉" to ReactionUse(2, 1))
        assertEquals(listOf("🎉", "👍", "❤️", "😂", "😮", "😢", "🔥", "👏"), Reactions.quickBar(uses, anyEmoji = false))
    }

    @Test fun recordingCountsAndKeeps64() {
        var uses = Reactions.record(emptyMap(), "🦄", 1)
        uses = Reactions.record(uses, "🦄", 2)
        assertEquals(ReactionUse(2, 2), uses["🦄"])
        val many = (0 until 64).associate { "e$it" to ReactionUse(1 + it, 10L + it) }
        val after = Reactions.record(many, "new", 999)
        assertEquals(64, after.size)
        assertFalse("e0" in after) // the least used goes
        assertTrue("new" in after)
    }

    @Test fun storedCountsRoundTripAndDropJunk() {
        val uses = mapOf("👍" to ReactionUse(3, 1_700_000_000_000))
        assertEquals(uses, Reactions.parseUses(Reactions.usesToJson(uses)))
        assertEquals(emptyMap<String, ReactionUse>(), Reactions.parseUses("not json"))
        assertEquals(mapOf("🔥" to ReactionUse(1, 5)), Reactions.parseUses("""{"🔥":{"count":0.5,"last":5},"x":{"count":"a"},"":{"count":1,"last":1}}"""))
    }

    @Test fun skinTones() {
        assertEquals("👍🏽", Reactions.withTone(EmojiEntry("👍", "thumbs up", toned = true), 3))
        assertEquals("🕵🏽", Reactions.withTone(EmojiEntry("🕵️", "detective", toned = true), 3))
        assertEquals("👩🏽‍💻", Reactions.withTone(EmojiEntry("👩‍💻", "woman technologist", toned = true), 3))
        assertEquals("🐶", Reactions.withTone(EmojiEntry("🐶", "dog face"), 3))
        assertEquals("👍", Reactions.withTone(EmojiEntry("👍", "thumbs up", toned = true), 0))
    }

    @Test fun theOneEmojiRule() {
        for (ok in listOf("👍", "❤️", "❤", "🦄", "👍🏽", "👨‍👩‍👧", "🏳️‍🌈", "🇮🇳", "🏴󠁧󠁢󠁥󠁮󠁧󠁿", "1️⃣", "#⃣", "❤️‍🔥")) assertTrue(ok, Reactions.isOneEmoji(ok))
        for (bad in listOf("a", "1", " ", "", "👍👍", "hi 👍", "👍‍", "🏽", "\u0007", "👍".repeat(17), "🇮")) assertFalse(bad, Reactions.isOneEmoji(bad))
    }

    @Test fun theBuiltInListLoadsAndEveryEntryIsOneEmoji() {
        val c = EmojiCatalog.builtIn
        assertEquals(9, c.groups.size)
        assertEquals("Smileys & Emotion", c.groups.first().name)
        assertEquals("Flags", c.groups.last().name)
        assertEquals(1849, c.all.size)
        for (e in c.all) {
            assertTrue("${e.emoji} ${e.name}", Reactions.isOneEmoji(e.emoji))
            for (t in 1..5) assertTrue("${e.name} tone $t", Reactions.isOneEmoji(Reactions.withTone(e, t)))
        }
        assertTrue(c.all.first { it.name == "thumbs up" }.toned)
    }

    @Test fun searchByWordStarts() {
        val c = EmojiCatalog.builtIn
        assertTrue(c.search("thumb up").any { it.emoji == "👍" })
        assertTrue(c.search("flag ind").any { it.name == "flag: India" })
        assertEquals("🦄", c.search("🦄").single().emoji)
        assertTrue(c.search("zzqqx").isEmpty())
        assertTrue(c.search("  ").isEmpty())
        assertEquals(listOf("o", "clock"), EmojiCatalog.words("O’clock"))
    }
}
