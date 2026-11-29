package com.fabrice.armoire

import android.app.Application

class ArmoireApp : Application() {
    lateinit var store: LocalStore
        private set

    override fun onCreate() {
        super.onCreate()
        store = LocalStore(this)
        Rappels.creerCanal(this)
    }
}
