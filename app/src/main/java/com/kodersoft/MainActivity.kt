package com.kodersoft

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.kodersoft.ui.SignalArApp
import com.kodersoft.ui.theme.SignalArTheme

class MainActivity : ComponentActivity() {

    private val appContainer: SignalArContainer by lazy {
        SignalArContainer(applicationContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            SignalArTheme {
                SignalArApp(container = appContainer)
            }
        }
    }
}
