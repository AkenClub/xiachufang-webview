package com.aken.xiachufang.webview.backup

import com.aken.xiachufang.webview.bookmarks.Bookmark
import com.aken.xiachufang.webview.bookmarks.Bookmarks
import com.aken.xiachufang.webview.bookmarks.Folder
import com.aken.xiachufang.webview.sites.SiteProfile
import com.aken.xiachufang.webview.userscripts.ScriptMetadata
import com.aken.xiachufang.webview.userscripts.ScriptSource
import com.aken.xiachufang.webview.userscripts.UserScript
import com.aken.xiachufang.webview.userscripts.UserScripts
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

enum class LibraryKind(val filename: String, val label: String) {
    BOOKMARKS("xiachufang-bookmarks", "收藏"),
    SCRIPTS("xiachufang-scripts", "脚本");
}

data class Libraries(val bookmarks: Bookmarks = Bookmarks(), val scripts: UserScripts = UserScripts())

sealed interface LibraryImport {
    data class SavedBookmarks(val data: Bookmarks) : LibraryImport
    data class SavedScripts(val data: UserScripts) : LibraryImport
    data class SingleScript(val script: UserScript) : LibraryImport
}

class LibraryFormat(private val site: SiteProfile) {
    fun export(data: Libraries, kind: LibraryKind, sequence: Long? = null): String =
        JSONObject().put("kind", kind.filename).put("formatVersion", 1)
            .put("data", when (kind) {
                LibraryKind.BOOKMARKS -> encodeBookmarks(data.bookmarks)
                LibraryKind.SCRIPTS -> encodeScripts(data.scripts)
            })
            .apply { sequence?.let { put("backupSequence", it) } }
            .toString()

    fun read(text: String, kind: LibraryKind): Pair<LibraryImport, Long> {
        val root = parseObject(text)
        require(root.getString("kind") == kind.filename && root.getInt("formatVersion") == 1) {
            "备份类型或格式版本不匹配"
        }
        val payload = root.getJSONObject("data")
        val library = when (kind) {
            LibraryKind.BOOKMARKS -> LibraryImport.SavedBookmarks(decodeBookmarks(payload))
            LibraryKind.SCRIPTS -> LibraryImport.SavedScripts(decodeScripts(payload))
        }
        return library to root.optLong("backupSequence", 0L).also { require(it >= 0 && it < Long.MAX_VALUE) }
    }

    fun encodeState(data: Libraries) = JSONObject()
        .put("bookmarks", encodeBookmarks(data.bookmarks))
        .put("scripts", encodeScripts(data.scripts)).toString()

    fun decodeState(text: String): Libraries = parseObject(text).let {
        Libraries(decodeBookmarks(it.getJSONObject("bookmarks")), decodeScripts(it.getJSONObject("scripts")))
    }

    private fun encodeBookmarks(data: Bookmarks) = JSONObject()
        .put("folders", array(data.folders) { JSONObject().put("id", it.id).put("name", it.name) })
        .put("recipes", array(data.recipes) {
            JSONObject().put("site", site.id).put("id", it.recipe.id).put("url", it.recipe.url)
                .put("title", it.title).put("name", it.name).put("folder", it.folderId ?: JSONObject.NULL)
                .put("coverUrl", it.coverUrl)
        })

    private fun decodeBookmarks(data: JSONObject): Bookmarks {
        val folders = data.getJSONArray("folders").objects {
            Folder(it.required("id"), it.required("name"))
        }
        require(folders.distinctBy(Folder::id).size == folders.size) { "文件夹标识重复" }
        require(folders.distinctBy(Folder::name).size == folders.size) { "文件夹名称重复" }
        val folderIds = folders.mapTo(hashSetOf(), Folder::id)
        val recipes = data.getJSONArray("recipes").objects { record ->
            val recipe = site.recipe(record.required("url"))
            require(recipe != null && record.required("site") == site.id && recipe.id == record.required("id")) {
                "备份包含无效的菜谱链接"
            }
            val folder = record.optional("folder")
            require(folder == null || folder in folderIds) { "菜谱引用了不存在的文件夹" }
            val cover = site.coverUrl(record.opt("coverUrl") as? String)
            Bookmark(recipe, record.required("title"), record.required("name"), folder, cover)
        }
        require(recipes.distinctBy { it.recipe.id }.size == recipes.size) { "备份中的菜谱重复" }
        return Bookmarks(folders, recipes)
    }

    private fun encodeScripts(data: UserScripts) = JSONObject()
        .put("enabled", data.enabled).put("builtinEnabled", data.builtinEnabled)
        .put("entries", array(data.entries) {
            JSONObject().put("id", it.id).put("site", site.id).put("name", it.name)
                .put("version", it.version ?: JSONObject.NULL).put("code", it.code).put("enabled", it.enabled)
                .put("source", it.source?.let { source -> JSONObject().put("id", source.id).put("version", source.version) }
                    ?: JSONObject.NULL)
                .put("values", JSONObject().apply {
                    it.values.toSortedMap().forEach { (key, value) -> put(key, parseValue(value)) }
                })
        })

    private fun decodeScripts(data: JSONObject): UserScripts {
        val entries = data.getJSONArray("entries").objects { record ->
            require(record.required("site") == site.id) { "备份包含其他站点的脚本" }
            val values = record.getJSONObject("values")
            val code = record.required("code")
            ScriptMetadata.parse(code)
            UserScript(
                id = record.required("id"), name = record.required("name"), version = record.optional("version"),
                code = code, enabled = record.strictBoolean("enabled"),
                source = if (record.isNull("source")) null else record.getJSONObject("source").let {
                    ScriptSource(it.required("id"), it.required("version"))
                },
                values = values.keys().asSequence().associateWith { jsonValue(values.get(it)) }
            )
        }
        require(entries.distinctBy(UserScript::id).size == entries.size) { "脚本标识重复" }
        return UserScripts(data.strictBoolean("enabled"), data.strictBoolean("builtinEnabled"), entries)
    }

    private fun parseObject(text: String) = parseValue(text.removePrefix("\uFEFF")) as? JSONObject
        ?: throw IllegalArgumentException("备份必须是 JSON 对象")

    private fun JSONObject.required(key: String): String = (get(key) as? String)?.takeIf(String::isNotBlank)
        ?: throw IllegalArgumentException("备份字段缺失或格式不正确")

    private fun JSONObject.optional(key: String): String? = if (isNull(key)) null else required(key)

    private fun JSONObject.strictBoolean(key: String) = get(key) as? Boolean
        ?: throw IllegalArgumentException("备份设置格式不正确")

    private fun <T> JSONArray.objects(transform: (JSONObject) -> T): List<T> =
        (0 until length()).map { transform(getJSONObject(it)) }

    private fun <T> array(items: List<T>, transform: (T) -> JSONObject) =
        JSONArray().apply { items.forEach { put(transform(it)) } }

    companion object {
        fun parseValue(text: String): Any = JSONTokener(text).run {
            val value = nextValue()
            require(nextClean() == '\u0000') { "JSON 包含多余内容" }
            value
        }

        fun jsonValue(value: Any): String = when (value) {
            is String -> JSONObject.quote(value)
            is Number -> JSONObject.numberToString(value)
            else -> value.toString()
        }
    }
}
