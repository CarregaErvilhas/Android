package com.ocarroeletrico.app

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.ocarroeletrico.uikit.applyThemeMode
import java.util.Locale

class CarroApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        applyThemeMode(this, graph.settings.theme)
        // Cache TTLs are enforced before anything reads the cache: nothing on disk stays forever.
        graph.sweepCache()
    }
}

class MainActivity : ComponentActivity() {
    /** Before Android 13 the per-app language has to be applied to the base context by hand. */
    override fun attachBaseContext(newBase: Context) {
        val tag = newBase.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("language", null)
        if (Build.VERSION.SDK_INT < 33 && tag != null) {
            val locale = Locale.forLanguageTag(tag)
            val config = Configuration(newBase.resources.configuration)
            config.setLocale(locale)
            config.setLayoutDirection(locale)
            super.attachBaseContext(newBase.createConfigurationContext(config))
        } else {
            super.attachBaseContext(newBase)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = (application as CarroApp).graph
        setContent { CarroRoot(graph) }
    }
}
