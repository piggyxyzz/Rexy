package com.rex.rexy

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.rex.rexy.ui.app.RexyApp
import com.rex.rexy.ui.theme.RexyTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            RexyTheme {
                RexyApp()
            }
        }
    }
}