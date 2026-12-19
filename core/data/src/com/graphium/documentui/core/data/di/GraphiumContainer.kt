package com.graphium.documentui.core.data.di

import android.content.Context
import com.graphium.documentui.core.data.db.GraphiumDatabase
import com.graphium.documentui.core.data.indexer.StorageIndexWorker
import com.graphium.documentui.core.data.operations.ArchiveEngine
import com.graphium.documentui.core.data.operations.FileOperationsEngine
import com.graphium.documentui.core.data.operations.TransferNotificationManager
import com.graphium.documentui.core.data.preferences.UserPreferencesRepository
import com.graphium.documentui.core.data.storage.StorageRepository
import com.graphium.documentui.core.data.tools.ApkInspector
import com.graphium.documentui.core.data.tools.BatchConverter
import com.graphium.documentui.core.data.tools.LocalShareServer
import com.graphium.documentui.core.data.tools.StorageAnalyzer
import com.graphium.documentui.core.data.tools.VaultManager

/**
 * Clean application-scoped dependency container for all feature modules.
 */
class GraphiumContainer(val appContext: Context) {
    val database: GraphiumDatabase = GraphiumDatabase.getInstance(appContext)
    val preferencesRepository: UserPreferencesRepository = UserPreferencesRepository(appContext)
    val archiveEngine: ArchiveEngine = ArchiveEngine()
    val transferNotificationManager: TransferNotificationManager = TransferNotificationManager(appContext)
    val fileOperations: FileOperationsEngine = FileOperationsEngine(
        context = appContext,
        database = database,
        archiveEngine = archiveEngine,
        notificationManager = transferNotificationManager
    )
    val storageRepository: StorageRepository = StorageRepository(
        context = appContext,
        database = database,
        preferencesRepository = preferencesRepository
    )
    val storageAnalyzer: StorageAnalyzer = StorageAnalyzer(database)
    val apkInspector: ApkInspector = ApkInspector(appContext)
    val vaultManager: VaultManager = VaultManager(appContext, database, preferencesRepository)
    val localShareServer: LocalShareServer = LocalShareServer()
    val batchConverter: BatchConverter = BatchConverter()

    fun triggerBackgroundIndex() {
        StorageIndexWorker.enqueueImmediate(appContext)
    }

    fun schedulePeriodicIndex() {
        StorageIndexWorker.schedulePeriodic(appContext)
    }

    fun observePdfAnnotations(filePath: String) =
        database.pdfAnnotationDao().observeForFile(filePath)

    suspend fun addPdfAnnotation(filePath: String, pageIndex: Int, noteText: String) {
        database.pdfAnnotationDao().insert(
            com.graphium.documentui.core.data.db.PdfAnnotationEntity(
                filePath = filePath,
                pageIndex = pageIndex,
                noteText = noteText,
                highlightColorHex = "#FFFACC15",
                createdAtMillis = System.currentTimeMillis()
            )
        )
    }
}

interface GraphiumContainerProvider {
    val container: GraphiumContainer
}

fun Context.graphiumContainer(): GraphiumContainer {
    val app = applicationContext
    check(app is GraphiumContainerProvider) {
        "Application class must implement GraphiumContainerProvider"
    }
    return app.container
}
