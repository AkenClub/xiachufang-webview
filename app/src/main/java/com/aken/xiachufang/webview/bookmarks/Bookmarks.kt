package com.aken.xiachufang.webview.bookmarks

import com.aken.xiachufang.webview.sites.RecipePage
import java.util.UUID

data class Folder(val id: String, val name: String)

data class Bookmark(
    val recipe: RecipePage,
    val title: String,
    val name: String,
    val folderId: String?,
    val coverUrl: String? = null
)

data class Bookmarks(
    val folders: List<Folder> = emptyList(),
    val recipes: List<Bookmark> = emptyList()
) {
    fun add(page: RecipePage, title: String, name: String, folderId: String?, coverUrl: String? = null): Bookmarks {
        if (recipes.any { it.recipe.id == page.id }) return this
        return copy(recipes = recipes + Bookmark(page, title, name.ifBlank { title }, folderId, coverUrl))
    }

    fun fillCover(id: String, coverUrl: String) = copy(recipes = recipes.map {
        if (it.recipe.id == id && it.coverUrl == null) it.copy(coverUrl = coverUrl) else it
    })

    fun edit(id: String, name: String, folderId: String?) = copy(recipes = recipes.map {
        if (it.recipe.id == id) it.copy(name = name.ifBlank { it.title }, folderId = folderId) else it
    })

    fun remove(id: String) = copy(recipes = recipes.filterNot { it.recipe.id == id })

    fun saveFolder(id: String?, name: String): Bookmarks {
        val newName = name.trim()
        require(newName.isNotEmpty()) { "请输入文件夹名称" }
        require(folders.none { it.id != id && it.name == newName }) { "已有同名文件夹" }
        return copy(folders = if (id == null) folders + Folder(UUID.randomUUID().toString(), newName)
            else folders.map { if (it.id == id) it.copy(name = newName) else it })
    }

    fun removeFolder(id: String) = copy(
        folders = folders.filterNot { it.id == id },
        recipes = recipes.map { if (it.folderId == id) it.copy(folderId = null) else it }
    )

    fun merge(incoming: Bookmarks): Bookmarks {
        val existingIds = recipes.mapTo(mutableSetOf()) { it.recipe.id }
        val additions = incoming.recipes.filter { existingIds.add(it.recipe.id) }
        val foldersByName = folders.associateByTo(linkedMapOf(), Folder::name)
        val folderIds = folders.mapTo(mutableSetOf(), Folder::id)
        val remapped = incoming.folders.associate { folder ->
            val target = foldersByName.getOrPut(folder.name) {
                if (folderIds.add(folder.id)) folder
                else folder.copy(id = UUID.randomUUID().toString()).also { folderIds.add(it.id) }
            }
            folder.id to target.id
        }
        val incomingById = incoming.recipes.associateBy { it.recipe.id }
        val enriched = recipes.map { saved ->
            val cover = incomingById[saved.recipe.id]?.coverUrl
            if (saved.coverUrl == null && cover != null) saved.copy(coverUrl = cover) else saved
        }
        return Bookmarks(foldersByName.values.toList(), enriched + additions.map {
            it.copy(folderId = remapped[it.folderId])
        })
    }
}
