package io.github.christiantwu.aevum.share

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import java.io.File
import java.io.FileNotFoundException

/**
 * Hands this app's setup to the other Aevum app, and to nothing else: every entry point checks that
 * the caller is that app and trusted by [SetupTrust]: signed with this app's key, or both apps with
 * keys of the author's. There is no custom permission, so builds signed with other keys still install
 * side by side; they just cannot copy.
 *
 * It reads only files and settings, never the app's live stores, so serving it does not start them.
 */
class SetupProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val context = checkedContext()
        return if (method == SetupContract.METHOD_DESCRIBE) SetupContract.describe(context) else null
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val context = checkedContext()
        val segments = uri.pathSegments
        val name = segments.getOrNull(1)
        if (mode != "r" || segments.size != 2 || segments[0] != "file" || name == null || name !in SetupContract.FILES) {
            throw FileNotFoundException(uri.toString())
        }
        // The file as it is on disk. AtomicFile.openRead would delete a write in progress.
        return ParcelFileDescriptor.open(File(context.filesDir, name), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun checkedContext(): Context {
        val context = context ?: throw SecurityException("not ready")
        val caller = Binder.getCallingUid()
        val pm = context.packageManager
        val sibling = siblingPackage(context.packageName)
        val isSibling = pm.getPackagesForUid(caller)?.contains(sibling) == true
        if (!isSibling || !SetupTrust.trustsCaller(pm, Process.myUid(), caller)) {
            throw SecurityException("only $sibling, signed like this app or by its author, may read its setup")
        }
        return context
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
