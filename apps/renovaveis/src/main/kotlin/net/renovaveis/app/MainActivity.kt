package net.renovaveis.app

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

class RenovaveisApp : Application() {
    lateinit var graph: RenovaveisGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = RenovaveisGraph(this)
        applyThemeMode(this, graph.state.theme)
        graph.cache.sweep()
    }
}

class MainActivity : ComponentActivity() {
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
        setContent { RenovaveisRoot((application as RenovaveisApp).graph) }
    }
}
