package com.mangaplus.app.reader.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponseParserTest {

	@Test
	fun `parses plain json array`() {
		assertEquals(
			listOf("مرحبا", "كيف حالك؟"),
			ResponseParser.parseLines("""["مرحبا","كيف حالك؟"]""", 2),
		)
	}

	@Test
	fun `parses json array wrapped in markdown and chatter`() {
		val raw = "Sure, here is the translation:\n```json\n[\"Hello\", \"Come here\", \"No way\"]\n```\nEnjoy"
		assertEquals(
			listOf("Hello", "Come here", "No way"),
			ResponseParser.parseLines(raw, 3),
		)
	}

	@Test
	fun `parses numbered list`() {
		assertEquals(
			listOf("مرحبا", "كيف حالك", "إلى اللقاء"),
			ResponseParser.parseLines("1. مرحبا\n2) كيف حالك\n3- إلى اللقاء", 3),
		)
	}

	@Test
	fun `parses bullets`() {
		assertEquals(
			listOf("one", "two"),
			ResponseParser.parseLines("- one\n- two", 2),
		)
	}

	@Test
	fun `parses single quoted line`() {
		assertEquals(
			listOf("Hi there"),
			ResponseParser.parseLines("\"  Hi there  \"", 1),
		)
	}

	@Test
	fun `throws when line count does not match`() {
		val result = runCatching { ResponseParser.parseLines("""["only one"]""", 2) }
		assertTrue(result.isFailure)
		assertTrue(result.exceptionOrNull() is TranslationException)
	}

	@Test
	fun `maps legacy provider ids`() {
		assertEquals(TranslationProvider.MLKIT, TranslationProvider.fromId("offline"))
		assertEquals(TranslationProvider.MLKIT, TranslationProvider.fromId(null))
		assertEquals(TranslationProvider.OPENAI, TranslationProvider.fromId("openai"))
		assertEquals(TranslationProvider.OPENAI, TranslationProvider.fromId("openrouter"))
		assertEquals(TranslationProvider.GEMINI, TranslationProvider.fromId("gemini"))
		assertEquals(TranslationProvider.LIBRETRANSLATE, TranslationProvider.fromId("mangaforge"))
	}

	@Test
	fun `normalizes language codes for ml kit`() {
		assertEquals("zh", TranslationConfig.normalizeCode("zh-CN"))
		assertEquals("he", TranslationConfig.normalizeCode("iw"))
		assertEquals("ar", TranslationConfig.normalizeCode("AR"))
	}

	@Test
	fun `detects right to left targets`() {
		assertTrue(TranslationConfig.isRtlLang("ar"))
		assertTrue(TranslationConfig.isRtlLang("fa-IR"))
		assertTrue(!TranslationConfig.isRtlLang("en"))
	}
}
