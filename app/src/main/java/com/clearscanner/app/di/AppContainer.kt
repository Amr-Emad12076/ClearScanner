package com.clearscanner.app.di

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import com.clearscanner.app.data.local.ClearScannerDatabase
import com.clearscanner.app.data.repository.DocumentRepositoryImpl
import com.clearscanner.app.data.storage.AndroidScanFileStorage
import com.clearscanner.app.domain.repository.DocumentRepository
import com.clearscanner.app.ui.home.HomeViewModel

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    private val database: ClearScannerDatabase by lazy {
        Room.databaseBuilder(
            appContext,
            ClearScannerDatabase::class.java,
            DATABASE_NAME,
        ).build()
    }

    private val scanFileStorage: AndroidScanFileStorage by lazy {
        AndroidScanFileStorage(appContext)
    }

    val documentRepository: DocumentRepository by lazy {
        DocumentRepositoryImpl(
            dao = database.scannedDocumentDao(),
            storage = scanFileStorage,
        )
    }

    val homeViewModelFactory: ViewModelProvider.Factory by lazy {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(HomeViewModel::class.java)) {
                    return HomeViewModel(documentRepository) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }

    private companion object {
        const val DATABASE_NAME = "clearscanner.db"
    }
}
