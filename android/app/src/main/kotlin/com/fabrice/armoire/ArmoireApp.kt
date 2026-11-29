package com.fabrice.armoire

import android.app.Application

class ArmoireApp : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var api: ArmoireApi
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        api = ArmoireApi(prefs, cacheDir)
    }
}
