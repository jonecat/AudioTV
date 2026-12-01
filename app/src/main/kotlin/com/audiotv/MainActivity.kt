package com.audiotv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.audiotv.ui.AudioTvApp
import com.audiotv.ui.AudioTvViewModel
import com.audiotv.ui.theme.AudioTvTheme

class MainActivity : ComponentActivity() {

    private val viewModel: AudioTvViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AudioTvTheme {
                AudioTvApp(viewModel = viewModel)
            }
        }
    }
}
