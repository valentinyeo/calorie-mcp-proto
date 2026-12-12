package ai.hypertask.calorie.domain

/**
 * Where an entry came from, as the ledger's badge shows it. The Worker stores `source`
 * (app, mcp, cli, photo, barcode) and `client_name` (the AI chat's label, or "Android");
 * this is the one place those two columns become a badge.
 */
public enum class EntrySource(public val label: String) {
    Claude("Claude"),
    ChatGptPhoto("ChatGPT · Photo"),
    ChatGpt("ChatGPT"),
    Cli("CLI"),
    Manual("Manual"),
    ;

    public companion object {
        /** Unknown combinations show Manual rather than the raw column value. */
        public fun from(source: String, clientName: String?): EntrySource {
            val client = clientName.orEmpty().lowercase()
            val chatGpt = "chatgpt" in client || "openai" in client
            return when {
                source == "cli" || client.startsWith("claude-code") -> Cli
                source == "photo" && chatGpt -> ChatGptPhoto
                source != "mcp" && source != "photo" -> Manual
                "claude" in client -> Claude
                chatGpt -> ChatGpt
                else -> Manual
            }
        }
    }
}
