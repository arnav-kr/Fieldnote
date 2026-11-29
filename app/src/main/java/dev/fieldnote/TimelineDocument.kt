package dev.fieldnote

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.security.MessageDigest

/** Re-read a user-selected export when its provider reports that it changed. */
internal object TimelineDocument {
    @Synchronized fun refresh(c:Context,uri:Uri):Int {
        val resolver=c.contentResolver
        val prefs=c.prefs()
        val modified=runCatching {
            resolver.query(uri,arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED),null,null,null)?.use {
                if(it.moveToFirst()) it.getLong(0) else 0L
            }
        }.getOrNull()?:0L
        val same=uri.toString()==prefs.getString("timelineDocument",null)
        if(same && modified>0 && modified==prefs.getLong("timelineModified",0)) return 0
        val bytes=requireNotNull(resolver.openInputStream(uri)).use {it.readBytes()}
        val digest=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)}
        val added=if(same && digest==prefs.getString("timelineDigest",null))0 else importHistory(Journal.get(c),bytes.toString(Charsets.UTF_8),"maps_import")
        prefs.edit().putString("timelineDocument",uri.toString()).putString("timelineDigest",digest).putLong("timelineModified",modified).apply()
        return added
    }
}
