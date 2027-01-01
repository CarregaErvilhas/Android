package com.ocarroeletrico.core.common

/** One AI app or site the "Perguntar à IA" sheet can hand a prompt to. */
data class AiApp(
    val id: String,
    val name: String,
    /** Android package when the app is usually installed; null for web-only assistants. */
    val packageName: String?,
    /** Public web address, opened in the browser when the app is not installed. */
    val url: String,
    /** Short note, e.g. what is free without an account. English, for the catalogue only. */
    val note: String = "",
)

/** Which answer the person wants from the AI. */
enum class PromptMode { Eli5, Completo }

/**
 * The "Perguntar à IA" catalogue and prompts. The sheet shares text with `Intent.ACTION_SEND`
 * (`text/plain`) or copies it to the clipboard; no package needs to be queried beyond ACTION_SEND.
 * Prompts are written per language, follow `brand/VOZ.md` (tu, no emojis, names as the group
 * writes them) and never carry personal data.
 */
object AgentPrompts {
    /** 16 assistants, in the order shown on the sheet. */
    val APPS: List<AiApp> = listOf(
        AiApp("chatgpt", "ChatGPT", "com.openai.chatgpt", "https://chatgpt.com/"),
        AiApp("claude", "Claude", "com.anthropic.claude", "https://claude.ai/"),
        AiApp("gemini", "Gemini", "com.google.android.apps.bard", "https://gemini.google.com/"),
        AiApp("copilot", "Microsoft Copilot", "com.microsoft.copilot", "https://copilot.microsoft.com/"),
        AiApp("perplexity", "Perplexity", "ai.perplexity.app.android", "https://www.perplexity.ai/"),
        AiApp("deepseek", "DeepSeek", "com.deepseek.chat", "https://chat.deepseek.com/"),
        AiApp("lechat", "Le Chat (Mistral)", "ai.mistral.chat", "https://chat.mistral.ai/"),
        AiApp("grok", "Grok", "ai.x.grok", "https://grok.com/"),
        AiApp("duckduckgo", "DuckDuckGo AI Chat", "com.duckduckgo.mobile.android", "https://duck.ai/"),
        AiApp("poe", "Poe", "com.poe.android", "https://poe.com/"),
        AiApp("pi", "Pi", "ai.inflection.pi", "https://pi.ai/"),
        AiApp("kimi", "Kimi", "com.moonshot.kimichat", "https://kimi.moonshot.cn/"),
        AiApp("qwen", "Qwen", "com.aliyun.tongyi", "https://chat.qwen.ai/"),
        AiApp("brave", "Brave Leo", "com.brave.browser", "https://search.brave.com/"),
        AiApp("meta", "Meta AI", null, "https://www.meta.ai/"),
        AiApp("huggingchat", "HuggingChat", null, "https://huggingface.co/chat/"),
    )

    /** Language tag: "pt" for pt-PT, anything else falls back to en-GB. */
    fun normaliseLang(lang: String): String = if (lang.lowercase().startsWith("pt")) "pt" else "en"

    /**
     * Modo Simples (ELI5): a short answer with no acronyms and no jargon, explaining any term it
     * has to use. [context] is a short phrase about where the question comes from (a guide, a station).
     */
    fun eli5Prompt(question: String, lang: String, context: String? = null): String {
        val q = question.trim()
        val where = context?.trim()?.takeIf { it.isNotEmpty() }
        return if (normaliseLang(lang) == "pt") buildString {
            append("Explica-me isto de forma simples, como se eu nunca tivesse ouvido falar do assunto: ")
            append("sem siglas, sem palavras difíceis e sem jargão. ")
            append("Se tiveres mesmo de usar um termo técnico, explica-o numa frase, entre parênteses. ")
            append("Responde primeiro à pergunta, em português de Portugal, e no fim diz em que fonte oficial te baseaste, se existir. ")
            append("Contexto: Portugal")
            if (where != null) append(", ").append(where)
            append(".\n\nPergunta: ").append(q)
        } else buildString {
            append("Explain this simply, as if I had never heard of the subject: ")
            append("no acronyms, no jargon and no technical words. ")
            append("If you must use a technical term, explain it in one sentence, in brackets. ")
            append("Answer the question first, in British English, and at the end name the official source you used, if there is one. ")
            append("Context: Portugal")
            if (where != null) append(", ").append(where)
            append(".\n\nQuestion: ").append(q)
        }
    }

    /**
     * Modo Completo: a full, rigorous answer with numbers, deadlines, the law and the source.
     * [context] is a short phrase about where the question comes from.
     */
    fun fullPrompt(question: String, lang: String, context: String? = null): String {
        val q = question.trim()
        val where = context?.trim()?.takeIf { it.isNotEmpty() }
        return if (normaliseLang(lang) == "pt") buildString {
            append("Responde de forma completa e rigorosa, em português de Portugal. ")
            append("Dá os números, os prazos e a lei ou a fonte oficial de cada facto, com o artigo quando existir. ")
            append("Se um valor depender do ano, do município ou do operador, diz de qual e o que muda. ")
            append("Se não souberes, diz que não sabes em vez de inventar. ")
            append("Contexto: Portugal, mobilidade elétrica e energia em casa")
            if (where != null) append(", ").append(where)
            append(".\n\nPergunta: ").append(q)
        } else buildString {
            append("Answer fully and rigorously, in British English. ")
            append("Give the numbers, deadlines and the law or official source for every fact, with the article where there is one. ")
            append("If a value depends on the year, the municipality or the operator, say which and what changes. ")
            append("If you do not know, say so instead of inventing it. ")
            append("Context: Portugal, electric mobility and home energy")
            if (where != null) append(", ").append(where)
            append(".\n\nQuestion: ").append(q)
        }
    }

    /** The text handed to `ACTION_SEND` or the clipboard. */
    fun prompt(mode: PromptMode, question: String, lang: String, context: String? = null): String = when (mode) {
        PromptMode.Eli5 -> eli5Prompt(question, lang, context)
        PromptMode.Completo -> fullPrompt(question, lang, context)
    }
}
