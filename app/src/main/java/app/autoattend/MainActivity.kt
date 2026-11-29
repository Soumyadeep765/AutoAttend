package app.autoattend

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.autoattend.telecom.DialerActivity
import app.autoattend.ui.AppViewModel
import app.autoattend.ui.navigation.AutoAttendScaffold
import app.autoattend.ui.theme.AutoAttendTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val appViewModel: AppViewModel = hiltViewModel()
            val theme by appViewModel.themeMode.collectAsStateWithLifecycle()
            AutoAttendTheme(theme) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AutoAttendScaffold(
                        onOpenDialer = {
                            startActivity(Intent(this, DialerActivity::class.java))
                        },
                    )
                }
            }
        }
    }
}
