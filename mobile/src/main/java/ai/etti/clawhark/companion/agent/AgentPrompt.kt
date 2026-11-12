package ai.etti.clawhark.companion.agent

/** What the user wants their agent to take over. Recordings are always included. */
enum class AgentScope(val key: String, val title: String, val blurb: String) {
    Transcripts(
        "transcripts",
        "Transcripts",
        "Turn recordings into speaker-labelled transcripts on your machine."
    ),
    WatchFace(
        "watch_face",
        "Watch face",
        "Let your agent put reminders and context on the ClawHark watch face."
    ),
    Health(
        "health",
        "Health & status",
        "Heart rate, HRV, stress, movement and battery evidence from the watch."
    );

    companion object {
        val Default = setOf(Transcripts, WatchFace, Health)
        fun fromKeys(keys: Set<String>) = entries.filter { it.key in keys }.toSet()
    }
}

/**
 * Builds the prompt a user pastes into their agent. The prompt is deliberately thin:
 * it points at the versioned guide in the repository (the source of truth) and carries
 * only what the guide cannot know — this install's OAuth client and the user's choices.
 */
object AgentPrompt {
    const val REPO_URL = "https://github.com/etticat/clawhark"
    const val GUIDE_PATH = "docs/AGENT_SETUP.md"
    const val GUIDE_URL = "$REPO_URL/blob/main/$GUIDE_PATH"

    fun build(
        clientId: String,
        clientSecret: String,
        accountEmail: String?,
        scopes: Set<AgentScope>
    ): String = buildString {
        appendLine("Set up ClawHark for me.")
        appendLine()
        appendLine(
            "ClawHark is an open-source Wear OS app. My watch records continuously and syncs " +
                "audio and health data to a ClawHark/ folder in my own Google Drive. There is no " +
                "ClawHark server or API: you work directly with that Drive folder, from this machine."
        )
        appendLine()
        appendLine("1. Get the tools")
        appendLine("   git clone $REPO_URL ~/.clawhark/repo   (git pull if it already exists)")
        appendLine("   Read ~/.clawhark/repo/$GUIDE_PATH completely before doing anything else.")
        appendLine("   It is the source of truth. Follow it over anything you remember about ClawHark.")
        appendLine()
        appendLine("2. Connect to my Google Drive")
        appendLine("   Run:")
        append("   python3 ~/.clawhark/repo/scripts/agent_setup.py --client-id ${shellQuote(clientId)}")
        if (clientSecret.isNotEmpty()) append(" --client-secret ${shellQuote(clientSecret)}")
        appendLine()
        appendLine("   It prints a link and a short code. Show me both and wait while I approve.")
        if (!accountEmail.isNullOrBlank()) {
            appendLine("   I will approve with $accountEmail, the account my watch uploads to.")
        } else {
            appendLine("   I will approve with the same Google account my watch uploads to.")
        }
        appendLine("   The script saves ~/.clawhark/credentials.json and checks it can see ClawHark/.")
        appendLine("   Never print, copy or send that file anywhere.")
        appendLine()
        appendLine("3. Install the ClawHark skill for your own runtime, as the guide describes.")
        appendLine()
        appendLine("4. Then set up:")
        appendLine("   - Recordings: pull new audio from Drive on a schedule and keep it organised by day.")
        if (AgentScope.Transcripts in scopes) {
            appendLine("   - Transcripts: transcribe new recordings with speaker labels. Ask me which")
            appendLine("     transcription provider to use before any audio leaves this machine.")
        }
        if (AgentScope.WatchFace in scopes) {
            appendLine("   - Watch face: learn to publish ClawHark/agent_face.json with the repo's payload")
            appendLine("     tools so you can put reminders and context on my watch. Publish one test face.")
        }
        if (AgentScope.Health in scopes) {
            appendLine("   - Health & status: learn to read the health JSONL (heart rate, HRV, stress,")
            appendLine("     movement, battery, recorder status) so you can answer questions about my day.")
        }
        appendLine()
        appendLine("5. Report back: what you installed, what is scheduled, where files live, and one")
        appendLine("   thing you learned from my most recent recording to prove the loop works.")
        appendLine()
        appendLine("Rules")
        appendLine("- My recordings are private. Keep them on this machine and in my Drive.")
        appendLine("- Do not delete anything from Drive unless I ask.")
        appendLine("- If a step fails, show me the exact error instead of working around it.")
    }.trimEnd()

    /** Single-quote for POSIX shells so the value survives a paste verbatim. */
    internal fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
