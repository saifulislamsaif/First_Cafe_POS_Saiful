package com.example.first_cafe_pos_saiful

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.first_cafe_pos_saiful.ui.PosNavHost
import com.example.first_cafe_pos_saiful.ui.theme.First_Cafe_POS_SaifulTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            First_Cafe_POS_SaifulTheme {
                PosNavHost()
            }
        }
    }
}
