package com.aken.xiachufang.webview.userscripts

enum class RunAt(val directive: String) {
    START("document-start"), END("document-end"), IDLE("document-idle");
}

data class ScriptMetadata(
    val directives: Map<String, List<String>> = emptyMap(),
    val header: IntRange? = null
) {
    fun first(key: String) = directives[key]?.firstOrNull()?.ifBlank { null }
    val runAt: RunAt get() = RunAt.entries.firstOrNull { it.directive == first("run-at") } ?: RunAt.IDLE
    val grants: Set<String> get() = directives["grant"].orEmpty().toSet()

    fun incompatibilities(documentStart: Boolean, storage: Boolean): List<String> = buildList {
        if (runAt == RunAt.START && !documentStart) add("当前 WebView 不支持 document-start")
        first("run-at")?.takeUnless { value -> RunAt.entries.any { it.directive == value } }?.let { add("@run-at $it") }
        listOf("require", "resource", "connect", "sandbox", "unwrap").filter(directives::containsKey).forEach { add("@$it") }
        (grants - SUPPORTED_GRANTS).forEach { add("@grant $it") }
        if (!storage && grants.any { it in STORAGE_GRANTS }) add("当前 WebView 不支持脚本存储")
    }

    companion object {
        val STORAGE_GRANTS = setOf(
            "GM_getValue", "GM_setValue", "GM_deleteValue", "GM_listValues",
            "GM.getValue", "GM.setValue", "GM.deleteValue", "GM.listValues"
        )
        private val SUPPORTED_GRANTS = STORAGE_GRANTS + setOf("none", "GM_addStyle")
        private val headerStart = Regex("""(?m)^[ \t]*//[ \t]*==UserScript==[ \t]*\r?$""")
        private val headerEnd = Regex("""(?m)^[ \t]*//[ \t]*==/UserScript==[ \t]*\r?$""")
        private val directive = Regex("""^\s*//\s*@([\w:-]+)(?:\s+(.*))?$""")

        fun parse(source: String): ScriptMetadata {
            val start = headerStart.find(source)
            val end = headerEnd.find(source, start?.range?.last?.plus(1) ?: 0)
            if (start == null && end == null) return ScriptMetadata()
            require(start != null && end != null) { "油猴元数据缺少开始或结束标记" }
            val metadata = source.substring(start.range.last + 1, end.range.first)
            val directives = metadata.lineSequence().mapNotNull { directive.matchEntire(it) }
                .groupBy({ it.groupValues[1] }, { it.groupValues[2].trim() })
            return ScriptMetadata(directives, start.range.first..end.range.last)
        }
    }
}

object ScriptFiles {
    fun import(source: String, fallback: String): UserScript {
        val code = source.removePrefix("\uFEFF")
        val leading = code.trimStart()
        require(leading.isNotEmpty() && leading.first() != '<' && '\u0000' !in code) { "请选择 JavaScript 脚本文件" }
        val meta = ScriptMetadata.parse(code)
        if (leading.startsWith("{") && !leading.startsWith("{\n") &&
            Regex("""^\{\s*"[^"]+"\s*:""").containsMatchIn(leading)) {
            throw IllegalArgumentException("请选择脚本或脚本库备份")
        }
        val originId = meta.first("xcf-source")
        val originVersion = meta.first("xcf-source-version")
        return UserScript(
            name = meta.first("name") ?: fallback.ifBlank { "导入脚本" },
            version = meta.first("version"),
            code = code,
            source = if (originId != null && originVersion != null) ScriptSource(originId, originVersion) else null
        )
    }

    fun export(script: UserScript): String {
        val metadata = ScriptMetadata.parse(script.code)
        val managed = setOf("name", "version", "xcf-source", "xcf-source-version")
        val directives = linkedMapOf("name" to listOf(script.name))
        script.version?.let { directives["version"] = listOf(it) }
        script.source?.let {
            directives["xcf-source"] = listOf(it.id)
            directives["xcf-source-version"] = listOf(it.version)
        }
        directives.putAll(metadata.directives.filterKeys { it !in managed })
        val body = metadata.header?.let { script.code.removeRange(it) } ?: script.code
        return buildString {
            appendLine("// ==UserScript==")
            directives.forEach { (name, values) ->
                values.forEach { appendLine("// @$name ${it.replace(Regex("[\\r\\n]+"), " ")}") }
            }
            appendLine("// ==/UserScript==")
            append(body.trimStart('\r', '\n'))
        }
    }
}
