package com.appextender.app

import android.app.Application
import com.appextender.app.data.AppPreferences
import com.appextender.app.data.DiagnosticStore
import com.appextender.app.data.ExtensionRepository
import com.appextender.app.runtime.JsExtensionRuntime
import com.appextender.app.update.GitHubAppUpdater

class AppExtenderApplication : Application() {

    lateinit var preferences: AppPreferences
        private set

    lateinit var jsRuntime: JsExtensionRuntime
        private set

    lateinit var repository: ExtensionRepository
        private set

    lateinit var diagnostics: DiagnosticStore
        private set

    lateinit var appUpdater: GitHubAppUpdater
        private set

    override fun onCreate() {
        super.onCreate()
        preferences = AppPreferences(this)
        jsRuntime = JsExtensionRuntime()
        repository = ExtensionRepository(
            context = this,
            onScriptChanged = { extId ->
                jsRuntime.invalidateExtension(extId)
                jsRuntime.clearStorage(extId)
            }
        )
        diagnostics = DiagnosticStore()
        appUpdater = GitHubAppUpdater()
    }
}
