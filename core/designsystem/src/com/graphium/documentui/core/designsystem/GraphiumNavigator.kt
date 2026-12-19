package com.graphium.documentui.core.designsystem

import com.graphium.documentui.core.model.DocumentItem
import com.graphium.documentui.core.model.FileCategory

/**
 * Clean navigation contract implemented by the host Activity so feature modules stay decoupled.
 */
interface GraphiumNavigator {
    fun openDirectory(path: String)
    fun openCategory(category: FileCategory)
    fun openFavorites()
    fun openFile(item: DocumentItem, siblingPaths: List<String> = emptyList())
    fun openFilePath(path: String, siblingPaths: List<String> = emptyList())
    fun openSearch()
    fun openCleaner()
    fun openVault()
    fun openLocalShare()
    fun openBatchConverter()
    fun openTrash()
    fun openSettings()
    fun requestAllFilesPermission()
    fun navigateBack()
}
