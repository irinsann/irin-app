package im.irin.app

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.IOException

private val Context.settingsStore by preferencesDataStore("navigation")
internal object NavigationSettings {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val key = intPreferencesKey("haptic")
    @Volatile private var value: Int? = null
    @JvmStatic fun level(context: Context) = value ?: context.getSharedPreferences("irin",0).getInt("haptic",2)
    @JvmStatic fun load(context: Context) {
        val app = context.applicationContext
        scope.launch {
            try {
                val data = app.settingsStore.edit { if (it[key] == null) it[key] = level(app) }
                if (value == null) value = data[key]
            } catch (_: IOException) {}
        }
    }
    fun set(context: Context, level: Int) {
        val app = context.applicationContext
        value = level
        scope.launch {
            try { app.settingsStore.edit { it[key] = value ?: level } }
            catch (_: IOException) { app.getSharedPreferences("irin",0).edit().putInt("haptic",level).apply() }
        }
    }
}
