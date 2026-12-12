package ai.hypertask.calorie.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class EntrySourceTest {
    @Test
    fun `an MCP entry from Claude shows Claude`() {
        assertEquals(EntrySource.Claude, EntrySource.from("mcp", "Claude"))
        assertEquals("Claude", EntrySource.from("mcp", "Claude").label)
    }

    @Test
    fun `a ChatGPT photo shows ChatGPT and Photo`() {
        assertEquals(EntrySource.ChatGptPhoto, EntrySource.from("photo", "ChatGPT"))
        assertEquals("ChatGPT · Photo", EntrySource.from("photo", "openai-mcp").label)
    }

    @Test
    fun `a ChatGPT chat entry shows ChatGPT`() {
        assertEquals(EntrySource.ChatGpt, EntrySource.from("mcp", "openai-mcp"))
    }

    @Test
    fun `the CLI and Claude Code show CLI`() {
        assertEquals(EntrySource.Cli, EntrySource.from("cli", null))
        assertEquals(EntrySource.Cli, EntrySource.from("mcp", "claude-code"))
        assertEquals("CLI", EntrySource.from("cli", "anything").label)
    }

    @Test
    fun `app entries and unknown combinations show Manual`() {
        assertEquals(EntrySource.Manual, EntrySource.from("app", "Android"))
        assertEquals(EntrySource.Manual, EntrySource.from("barcode", null))
        assertEquals(EntrySource.Manual, EntrySource.from("mcp", null))
        assertEquals(EntrySource.Manual, EntrySource.from("mcp", "Grok"))
        assertEquals(EntrySource.Manual, EntrySource.from("app", "Claude"))
        assertEquals("Manual", EntrySource.from("something-new", "Claude").label)
    }
}
