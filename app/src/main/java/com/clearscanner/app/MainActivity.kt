package com.clearscanner.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clearscanner.app.ui.home.HomeScreen
import com.clearscanner.app.ui.home.HomeViewModel
import com.clearscanner.app.ui.theme.ClearScannerTheme

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        if (AppCompatDelegate.getApplicationLocales().isEmpty) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(DEFAULT_LOCALE_TAG))
        }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val appContainer = (application as ClearScannerApplication).container

        setContent {
            ClearScannerTheme {
                val homeViewModel: HomeViewModel = viewModel(
                    factory = appContainer.homeViewModelFactory,
                )
                HomeScreen(viewModel = homeViewModel)
            }
        }
    }

    private companion object {
        const val DEFAULT_LOCALE_TAG = "ar"
    }
}
