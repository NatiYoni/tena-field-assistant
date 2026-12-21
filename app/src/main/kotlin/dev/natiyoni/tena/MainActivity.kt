package dev.natiyoni.tena

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.natiyoni.tena.ui.TenaTheme
import dev.natiyoni.tena.ui.TenaUi

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { TenaTheme { TenaUi(application as TenaApp) } }
    }
}
