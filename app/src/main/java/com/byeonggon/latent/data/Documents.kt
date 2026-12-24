package com.byeonggon.latent.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns

/**
 * Whether the document at [uri] is known to hold nothing, as the one a save dialog has just made does: false when
 * its provider does not say or cannot be asked. A file about to be written over is the person's until it has been
 * opened, unless it is empty; this tells the two apart.
 */
internal fun ContentResolver.holdsNothing(uri: Uri): Boolean = try {
    query(uri, arrayOf(OpenableColumns.SIZE), null, null)?.use { cursor ->
        // By its name: a provider may answer with other columns than those asked for.
        val column = cursor.getColumnIndex(OpenableColumns.SIZE)
        column >= 0 && cursor.moveToFirst() && !cursor.isNull(column) && cursor.getLong(column) == 0L
    } ?: false
} catch (e: Exception) {
    // The provider is another app, and fails in ways of its own.
    false
}
