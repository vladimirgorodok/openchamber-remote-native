package ru.openchamber.remote.ocremote.util

/** Результат разбора markdown-строки на фрагменты. */
data class MdFragment(val type: FragType, val content: String)

enum class FragType { TEXT, BOLD, ITALIC, CODE, STRIKETHROUGH }

/**
 * Простой парсер inline-markdown: разбивает строку на фрагменты с типом.
 * Не требует Compose-специфичных типов — работает с простыми строками.
 */
fun parseInlineMarkdown(md: String): List<MdFragment> {
    if (md.isBlank()) return listOf(MdFragment(FragType.TEXT, ""))

    val result = mutableListOf<MdFragment>()
    val fmt = md.trim()
    val len = fmt.length
    var i = 0

    while (i < len) {
        val ch = fmt[i]

        // ~~strikethrough~~
        if (ch == '~' && i + 1 < len && fmt[i + 1] == '~') {
            val end = fmt.indexOf("~~", i + 2)
            if (end > i) {
                result.add(MdFragment(FragType.STRIKETHROUGH, fmt.substring(i + 2, end)))
                i = end + 2
                continue
            }
        }

        // `code`
        if (ch == '`') {
            val end = fmt.indexOf('`', i + 1)
            if (end > i) {
                result.add(MdFragment(FragType.CODE, fmt.substring(i + 1, end)))
                i = end + 1
                continue
            }
        }

        // **bold** — приоритетнее *
        if (ch == '*' && i + 1 < len && fmt[i + 1] == '*') {
            val end = fmt.indexOf("**", i + 2)
            if (end > i) {
                result.add(MdFragment(FragType.BOLD, fmt.substring(i + 2, end)))
                i = end + 2
                continue
            }
        }

        // *italic* (одинарная)
        if (ch == '*') {
            val end = fmt.indexOf('*', i + 1)
            if (end > i) {
                result.add(MdFragment(FragType.ITALIC, fmt.substring(i + 1, end)))
                i = end + 1
                continue
            }
        }

        // Обычный текст — накапливаем до следующего спецсимвола
        val buf = StringBuilder()
        while (i < len && fmt[i] !in setOf('*', '`', '~')) {
            buf.append(fmt[i])
            i++
        }
        if (buf.isNotEmpty()) {
            result.add(MdFragment(FragType.TEXT, buf.toString().trim()))
        } else {
            // Символ-одиночка (не начало разметки — спецсимвол сам по себе)
            result.add(MdFragment(FragType.TEXT, fmt[i].toString()))
            i++
        }
    }

    return result.filterNot { it.type == FragType.TEXT && it.content.isBlank() }
}

/** Разделить markdown на блоки по код-фенсам. */
fun splitFences(md: String): List<MdFence> {
    val result = mutableListOf<MdFence>()
    val parts = md.split("```")
    for (idx in parts.indices) {
        if (idx % 2 == 1) {
            val block = parts[idx].trim()
            var lang = ""
            var code = block
            val nl = block.indexOf('\n')
            if (nl > 0) {
                lang = block.substring(0, nl).trim()
                code = block.substring(nl).trim()
            } else if (block.length > 0) {
                // ```text одна строка — это сам код
                code = block
            }
            result.add(MdFence(isCode = true, lang = lang, content = code))
        } else if (parts[idx].isNotBlank()) {
            result.add(MdFence(isCode = false, lang = "", content = parts[idx].trim()))
        }
    }
    return result
}

data class MdFence(val isCode: Boolean, val lang: String, val content: String)