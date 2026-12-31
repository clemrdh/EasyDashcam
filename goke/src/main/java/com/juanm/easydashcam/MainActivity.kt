package com.juanm.easydashcam

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.juanm.easydashcam.ui.goke.GokeHome
import com.juanm.easydashcam.ui.theme.EasyDashcamTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            EasyDashcamTheme {
                GokeHome()
            }
        }
    }
}
