package app.aiomusic

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels

class MainActivity : ComponentActivity() {
    private val vm: MainVM by viewModels()
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        vm.initPlayer()
        WidgetRecents.openPlaylist = {
            vm.playlist?.let { p ->
                OpenPlaylist(p.info.id, p.info.name, p.info.cover, p.tracks.map { it.id }.toSet())
            }
        }
        WidgetRecents.attach(applicationContext)
        handleIntent(intent)
        setContent {
            AppTheme { AppRoot(vm) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        val id = i?.getStringExtra("album_id") ?: return
        i.removeExtra("album_id")
        if (id.startsWith("pl_")) {
            WidgetRecents.playPlaylist(applicationContext, id.removePrefix("pl_"))
        } else {
            vm.playFromWidget(id)
        }
    }
}
