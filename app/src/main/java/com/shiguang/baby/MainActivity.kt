package com.shiguang.baby

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.shiguang.baby.ui.navigation.AppNavigation
import com.shiguang.baby.ui.theme.ShiGuangTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleOAuthIntent(intent)
        setContent {
            ShiGuangTheme {
                AppNavigation()
            }
        }
    }


    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthIntent(intent)
    }

    private fun handleOAuthIntent(intent: Intent?) {
        runCatching {
            ShiGuangApp.instance.baiduAuthRepository.handleOAuthIntent(intent)
        }
    }
}
