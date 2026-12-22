package app.aiomusic

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier

class TvActivity : ComponentActivity() {
    private val vm: MainVM by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vm.initPlayer()
        setContent {
            AppTheme {
                Box(Modifier.fillMaxSize()) {
                    AppRoot(vm)
                    if (vm.signedIn && vm.showNow) TvNowPlaying(vm)
                }
            }
        }
    }
}
