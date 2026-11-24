package dev.fieldnote

import android.app.Application

class FieldnoteApp : Application() {
    private var bridge: QueryServer? = null

    fun startBridge() {
        if (bridge == null) bridge = QueryServer(this)
    }
}
