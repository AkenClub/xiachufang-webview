package com.aken.xiachufang.webview

import android.app.Application
import com.aken.xiachufang.webview.backup.LibraryFiles
import com.aken.xiachufang.webview.backup.LibraryStore
import com.aken.xiachufang.webview.backup.SharedBackups
import com.aken.xiachufang.webview.bookmarks.CoverImages
import com.aken.xiachufang.webview.sites.SiteProfile
import java.util.concurrent.Executors

class RecipeApplication : Application() {
    val site = SiteProfile()
    val worker = Executors.newSingleThreadExecutor()
    val transfers = Executors.newSingleThreadExecutor()
    val store by lazy { LibraryStore(this, site) }
    val files by lazy { LibraryFiles(contentResolver, store.format) }
    val backups by lazy { SharedBackups(this, store, worker) }
    internal val covers by lazy { CoverImages(this, site) }

    override fun onCreate() {
        super.onCreate()
        store.onChange = backups::schedule
        backups.schedule()
    }
}
