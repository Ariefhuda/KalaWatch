package com.kalawatch

import android.app.Application
import com.kalawatch.link.Jam

class KalaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Jam.init(this)
    }
}
