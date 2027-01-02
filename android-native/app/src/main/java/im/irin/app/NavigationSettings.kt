package im.irin.app

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.*
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

private val Context.settingsStore by preferencesDataStore("navigation")

// Keep synchronous bootstrap values for attachBaseContext, before Compose or DataStore starts.
internal object NavigationSettings {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val values = ConcurrentHashMap<String,Int>()
    private val defaults = mapOf("scale" to 0,"font" to 0,"mode" to 0,"language" to 0,"haptic" to 2)

    @JvmStatic fun get(context: Context, name: String): Int =
        values[name] ?: context.getSharedPreferences("irin",0).getInt(name,defaults.getValue(name))

    @JvmStatic fun load(context: Context) {
        val app = context.applicationContext
        scope.launch {
            try {
                val data = app.settingsStore.edit { prefs ->
                    for(name in defaults.keys) {
                        val key=intPreferencesKey(name)
                        if (prefs[key] == null) prefs[key] = get(app,name)
                    }
                }
                for(name in defaults.keys) data[intPreferencesKey(name)]?.let { values.putIfAbsent(name,it) }
            } catch (_: IOException) { /* Bootstrap preferences remain available. */ }
        }
    }

    fun set(context: Context, name: String, level: Int, onSaved: () -> Unit) {
        val app = context.applicationContext
        scope.launch {
            try {
                app.settingsStore.edit { it[intPreferencesKey(name)] = level }
                app.getSharedPreferences("irin",0).edit().putInt(name,level).apply()
                values[name] = level
                withContext(Dispatchers.Main) { onSaved() }
            } catch (_: IOException) {
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(app,Ui.t("保存失败"),android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
