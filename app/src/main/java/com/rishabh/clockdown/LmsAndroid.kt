package com.rishabh.clockdown

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** The LMS screens (shared with the iPhone app) do their Android work through this: the same calls the screens made before. */
class AndroidLmsActions(private val ctx: Context) : LmsActions {
    override fun open(path: String) = LmsWebActivity.open(ctx, path)
    override fun openInBrowser(path: String) = LmsWebActivity.openInBrowser(ctx, path)
    override fun openUrl(url: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) } } // the YouTube app, or the browser
    override suspend fun fetchFile(item: LmsItem): LmsFile? = withContext(Dispatchers.IO) { LmsFiles.fetch(ctx, item) }?.let { LmsFile(it.name, it) }
    override fun viewFile(f: LmsFile) = viewFile(ctx, f.handle as File)
    override fun shareFile(f: LmsFile) = shareFile(ctx, f.handle as File)
    override fun toast(text: String) = Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()
    override fun openStore(appId: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=$appId")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/apps/details?id=$appId"))) } }
    }
    override suspend fun leaderboard(courseId: Int) = withContext(Dispatchers.IO) { LmsSync.leaderboard(ctx, courseId) }
    override suspend fun refreshAssign(cmid: Int) = withContext(Dispatchers.IO) { LmsSync.refreshAssign(ctx, cmid) }
}

private fun mimeOf(f: File) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"

/** False when no app on this phone can open the file (the caller then says so properly, instead of a toast that is easy to miss). */
internal fun viewFile(ctx: Context, f: File): Boolean {
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
    return try { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeOf(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); true }
    catch (e: ActivityNotFoundException) { false }
}

internal fun shareFile(ctx: Context, f: File) {
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mimeOf(f)).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share ${f.name}"))
}
