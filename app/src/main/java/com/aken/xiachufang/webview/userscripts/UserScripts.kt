package com.aken.xiachufang.webview.userscripts

import java.util.UUID

data class ScriptSource(val id: String, val version: String)

data class UserScript(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val version: String? = null,
    val code: String,
    val enabled: Boolean = false,
    val source: ScriptSource? = null,
    val values: Map<String, String> = emptyMap()
)

data class UserScripts(
    val enabled: Boolean = true,
    val builtinEnabled: Boolean = true,
    val entries: List<UserScript> = emptyList()
) {
    fun save(script: UserScript, builtinId: String): UserScripts {
        val old = entries.firstOrNull { it.id == script.id }
        val entry = script.copy(values = old?.values ?: script.values)
        return copy(
            builtinEnabled = builtinEnabled && !(script.enabled && script.source?.id == builtinId),
            entries = if (old == null) entries + entry else entries.map { if (it.id == entry.id) entry else it }
        )
    }

    fun toggle(id: String, enabled: Boolean, builtinId: String): UserScripts {
        val old = entries.firstOrNull { it.id == id } ?: return this
        return save(old.copy(enabled = enabled), builtinId)
    }

    fun useBuiltin(builtinId: String) = copy(
        builtinEnabled = true,
        entries = entries.map { if (it.source?.id == builtinId) it.copy(enabled = false) else it }
    )

    fun remove(id: String) = copy(entries = entries.filterNot { it.id == id })

    fun move(id: String, offset: Int): UserScripts {
        val index = entries.indexOfFirst { it.id == id }
        val destination = index + offset
        if (index == -1 || destination !in entries.indices) return this
        return copy(entries = entries.toMutableList().apply { add(destination, removeAt(index)) }.toList())
    }

    fun setValue(id: String, key: String, value: String?): UserScripts {
        require(key.length <= 4096) { "脚本键名过长" }
        return copy(entries = entries.map { script ->
            if (script.id != id) script else script.copy(values =
                if (value == null) script.values - key else script.values + (key to value))
        })
    }

    fun merge(incoming: UserScripts, restoreSettings: Boolean, builtinId: String): UserScripts {
        val known = entries.mapTo(mutableSetOf()) { it.id }
        val combined = entries + incoming.entries.filter { known.add(it.id) }
        val hasReplacement = combined.any { it.enabled && it.source?.id == builtinId }
        return copy(
            enabled = if (restoreSettings) incoming.enabled else enabled,
            builtinEnabled = !hasReplacement && if (restoreSettings) incoming.builtinEnabled else builtinEnabled,
            entries = combined
        )
    }
}
