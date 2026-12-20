package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.61: Translate's third step, the translation said aloud. */
class TranslateSpeakTest {
    @Test fun theModelsOwnNameForALanguage() {
        val mixed = listOf("auto", "en", "zh", "german", "pt", "beijing_dialect")
        assertEquals("german", TranslateSpeak.langCode("German", mixed))
        assertEquals("en", TranslateSpeak.langCode("English", mixed))
        assertEquals("pt", TranslateSpeak.langCode("Portuguese", mixed))
        assertEquals("de-DE", TranslateSpeak.langCode("German", listOf("en-US", "de-DE")))
        assertNull(TranslateSpeak.langCode("Dutch", mixed))
        assertNull(TranslateSpeak.langCode("Ukrainian", listOf("en", "de")))
    }

    @Test fun noListMeansUnknownNotRefused() {
        assertEquals("", TranslateSpeak.langCode("Dutch", emptyList()))
        assertEquals("", TranslateSpeak.langCode("Dutch", listOf("auto", "NA")))
    }

    @Test fun aVoiceOfTheLanguageWhereVoicesAreNamedByLanguage() {
        val byLang = listOf("en-Emma_woman", "en-Carter_man", "de-Anna_woman", "fr-Luc_man")
        assertEquals("de-Anna_woman" to true, TranslateSpeak.speaker("German", byLang, "en-Emma_woman"))
        assertEquals("en-Carter_man" to true, TranslateSpeak.speaker("English", byLang, "en-Carter_man"))
        assertEquals(null to false, TranslateSpeak.speaker("Polish", byLang, "en-Emma_woman"))
    }

    @Test fun otherVoicesTheSavedOneOrNone() {
        val plain = listOf("aiden", "serena")
        assertEquals("serena" to true, TranslateSpeak.speaker("German", plain, "serena"))
        assertEquals(null to true, TranslateSpeak.speaker("German", plain, "F1"))
        assertEquals(null to true, TranslateSpeak.speaker("German", emptyList(), null))
    }

    @Test fun marksAreNotSpoken() {
        val said = TranslateSpeak.plain("# Menu\n\n- **Soup** 5.50\n- [Wine](https://x.example/w) `red`\n\n| a | b |\n|---|---|\n| 1 | 2 |")
        assertFalse(said.contains("#") || said.contains("*") || said.contains("|") || said.contains("`") || said.contains("https"))
        assertTrue(said.contains("Menu") && said.contains("Soup 5.50") && said.contains("Wine"))
    }

    @Test fun whatCameOfItSurvivesTheTrip() {
        for (s in listOf(TranslateSpeak.Said("a.wav"), TranslateSpeak.Said("a.wav", live = true), TranslateSpeak.Said(why = "Not said aloud: x | y"),
            TranslateSpeak.Said("a.wav", note = "Said in X's own voice: it doesn't take your saved voice.")))
            assertEquals(s, TranslateSpeak.unpack(TranslateSpeak.pack(s)))
    }

    /**
     * 5.8.63, with the Tiiny's real answer (MOSS-TTS-Nano-100M, POST /v1/audio/speech with a saved voice, 18 Dec 2026
     * 10:57, from the app's log): the error's words hold no status, so a refusal is told by the status itself.
     */
    @Test fun aRefusedVoiceIsToldByItsStatusNotItsWords() {
        val real = "{\"error\":{\"message\":\"voice_clone requires only reference audio; continuation accepts text alone or both prompt text and audio\",\"type\":\"invalid_request\"}}"
        val reply = Reply(400, real.toByteArray())
        assertEquals("voice_clone requires only reference audio; continuation accepts text alone or both prompt text and audio", reply.error())
        assertFalse(reply.error().contains("400"))
        assertTrue(RefusedRequest.isOne(reply.code))
        assertTrue(RefusedRequest.isOne(422))
        assertFalse(RefusedRequest.isOne(500)) // a fault while speaking: no other voice is tried
        assertFalse(RefusedRequest.isOne(200))
        // Still a MediaException: everything that catches those keeps working.
        assertTrue((RefusedRequest(400, reply.error()) as Exception) is MediaException)
    }

    private fun tts(id: String, loaded: Boolean = false) =
        ModelInfo(id = id, name = id.substringAfterLast('/'), type = "Text-to-Speech", npuUsage = 2.0, loadTimeSec = null, status = if (loaded) "running" else "stopped", busy = false)

    @Test fun automaticsOrderGoesThroughEverySpeakingModel() {
        val models = listOf(tts("z/Vibe"), tts("a/Omni", loaded = true), tts("m/Moss", loaded = true), tts("k/Kokoro"), tts("c/Cosy"))
        val order = TranslateSpeak.automaticOrder(models, small = listOf("m/Moss", "k/Kokoro"), large = listOf("z/Vibe"))
        // Loaded first (the recommended small one ahead), then recommended small, recommended large, the rest by name.
        assertEquals(listOf("m/Moss", "a/Omni", "k/Kokoro", "z/Vibe", "c/Cosy"), order.map { it.id })
        assertEquals("m/Moss", TranslateSpeak.automatic(models, listOf("m/Moss", "k/Kokoro"), listOf("z/Vibe"))?.id)
        assertNull(TranslateSpeak.automatic(emptyList(), listOf("m/Moss"), emptyList()))
    }

    @Test fun aModelKnownNotToSpeakALanguageIsPassedOverForThatLanguageOnly() {
        val order = listOf(tts("m/Moss", loaded = true), tts("a/Omni"), tts("k/Kokoro"))
        val silent = mapOf("m/Moss" to setOf("Dutch", "Polish"), "k/Kokoro" to setOf("Dutch"))
        assertEquals(listOf("a/Omni"), TranslateSpeak.mayYetSpeak(order, "Dutch") { silent[it].orEmpty() }.map { it.id })
        assertEquals(listOf("m/Moss", "a/Omni", "k/Kokoro"), TranslateSpeak.mayYetSpeak(order, "English") { silent[it].orEmpty() }.map { it.id })
    }

    @Test fun whatIsRememberedGoesIntoTheSettingsAndBack() {
        assertEquals(emptySet<String>(), TranslateSpeak.silentFrom(""))
        assertEquals("Dutch|Polish", TranslateSpeak.silentTo(setOf("Polish", "Dutch")))
        assertEquals(setOf("Dutch", "Polish"), TranslateSpeak.silentFrom("Dutch|Polish"))
    }

    @Test fun whatWasLearntHoldsOnlyForThatVersion() {
        val at = TranslateSpeak.stamp("20261119", "0.1.62")
        assertFalse(TranslateSpeak.stale(at, "20261119", "0.1.62"))
        assertTrue("an updated model is tried again", TranslateSpeak.stale(at, "20261212", "0.1.62"))
        assertTrue("so is every model after a TiinyOS update", TranslateSpeak.stale(at, "20261119", "0.1.63"))
        assertFalse("TiinyOS not known right now: it stays", TranslateSpeak.stale(at, "20261119", null))
        assertTrue("noted before 5.8.77, without a version: tried again once", TranslateSpeak.stale("", "20261119", "0.1.62"))
    }

    @Test fun silentTravelsWithWhatWasSaid() {
        val s = TranslateSpeak.unpack(TranslateSpeak.pack(TranslateSpeak.Said(why = "Not said aloud: X doesn't speak Dutch.", silent = true)))
        assertTrue(s.silent)
        assertFalse(TranslateSpeak.unpack(TranslateSpeak.pack(TranslateSpeak.Said(file = "a.wav"))).silent)
    }
}
