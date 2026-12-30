package com.pocketcode.app

import android.app.Application

class PocketCodeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Eagerly create the engine so configuration survives Activity recreation.
        com.pocketcode.app.engine.Engine.get(this)
    }
}
