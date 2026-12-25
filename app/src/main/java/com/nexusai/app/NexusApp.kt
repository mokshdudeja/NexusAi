package com.nexusai.app

import android.app.Application
import com.nexusai.app.di.AppContainer

class NexusApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
