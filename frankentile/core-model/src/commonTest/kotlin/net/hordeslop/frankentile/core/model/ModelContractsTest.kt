// SPDX-License-Identifier: Apache-2.0 OR Unlicense
package net.hordeslop.frankentile.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

class ModelContractsTest {

    @Test
    fun defaultUploadAndExportFormatsDefaultToPng() {
        val tileConfig = TileConfig()
        assertEquals(UploadFormat.PNG, tileConfig.uploadFormat)

        val exportConfig = ExportConfig()
        assertEquals(ExportFormat.PNG, exportConfig.format)

        val meta = ImageMetadata(width = 100, height = 100, hasAlpha = false)
        assertEquals(UploadFormat.PNG, meta.sourceFormat)

        val appSettings = AppSettings()
        assertEquals(UploadFormat.PNG, appSettings.defaultTileConfig.uploadFormat)
        assertEquals(ExportFormat.PNG, appSettings.defaultExportConfig.format)
    }
}
