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
}
