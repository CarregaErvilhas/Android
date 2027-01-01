package com.ocarroeletrico.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentPromptsTest {
    @Test
    fun catalogueHasAtLeast14AssistantsWithUniqueIds() {
        assertTrue(AgentPrompts.APPS.size >= 14)
        assertEquals(AgentPrompts.APPS.size, AgentPrompts.APPS.map { it.id }.distinct().size)
        assertEquals(AgentPrompts.APPS.size, AgentPrompts.APPS.map { it.name }.distinct().size)
        assertTrue(AgentPrompts.APPS.all { it.url.startsWith("https://") })
        assertTrue(AgentPrompts.APPS.any { it.packageName == null })
        assertTrue(AgentPrompts.APPS.any { it.packageName != null })
    }

    @Test
    fun eli5PromptForbidsAcronymsInBothLanguages() {
        val pt = AgentPrompts.eli5Prompt("O que é o NAP?", "pt-PT")
        assertTrue(pt.contains("sem siglas"))
        assertTrue(pt.contains("português de Portugal"))
        assertTrue(pt.contains("O que é o NAP?"))
        val en = AgentPrompts.eli5Prompt("What is the NAP?", "en-GB")
        assertTrue(en.contains("no acronyms"))
        assertTrue(en.contains("British English"))
        assertNotEquals(pt, en)
    }

    @Test
    fun completePromptAsksForNumbersDeadlinesAndSources() {
        val pt = AgentPrompts.fullPrompt("Quanto custa carregar em casa?", "pt")
        assertTrue(pt.contains("números"))
        assertTrue(pt.contains("prazos"))
        assertTrue(pt.contains("lei"))
        val en = AgentPrompts.fullPrompt("How much does home charging cost?", "en")
        assertTrue(en.contains("numbers"))
        assertTrue(en.contains("deadlines"))
    }

    @Test
    fun promptsCarryContextAndNoEmojis() {
        val text = AgentPrompts.prompt(PromptMode.Eli5, "O que é o ohmigo?", "pt", "guia carregamento-publico")
        assertTrue(text.contains("ohmigo"))
        assertTrue(text.contains("guia carregamento-publico"))
        assertFalse(text.any { Character.getType(it) == Character.SURROGATE.toInt() })
        assertFalse(text.contains("você", ignoreCase = true))
        assertEquals("pt", AgentPrompts.normaliseLang("pt-PT"))
        assertEquals("pt", AgentPrompts.normaliseLang("PT"))
        assertEquals("en", AgentPrompts.normaliseLang("fr-FR"))
    }
}
