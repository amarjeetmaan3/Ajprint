package com.ajprint.app.printing.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IppPrintFormatSelectorTest {
    @Test fun prefersImplementedPcl5BeforePdf() {
        val profile = PrinterCapabilityProfile(documentFormats = setOf("application/pdf", "application/vnd.hp-pcl"))
        assertEquals(PrintFormat.PCL5, IppPrintFormatSelector.select(profile, 3, preferColor = false))
    }
    @Test fun prefersPdfForColorWhenAvailable() {
        val profile = PrinterCapabilityProfile(documentFormats = setOf("application/pdf", "application/vnd.hp-pcl"), colorSupported = true)
        assertEquals(PrintFormat.PDF, IppPrintFormatSelector.select(profile, 2, preferColor = true))
    }
    @Test fun selectsPwgRasterOnlyWhenAdvertised() {
        val profile = PrinterCapabilityProfile(documentFormats = setOf("image/pwg-raster"))
        assertEquals(PrintFormat.PWG_RASTER, IppPrintFormatSelector.select(profile, 2, preferColor = false))
    }
    @Test fun doesNotMistakePclXlForPcl5() {
        val profile = PrinterCapabilityProfile(documentFormats = setOf("application/vnd.hp-pclxl"))
        assertNull(IppPrintFormatSelector.select(profile, 1))
    }
    @Test fun onlySelectsJpegOrPngForSinglePage() {
        val profile = PrinterCapabilityProfile(documentFormats = setOf("image/jpeg"))
        assertNull(IppPrintFormatSelector.select(profile, 2))
        assertEquals(PrintFormat.JPEG, IppPrintFormatSelector.select(profile, 1))
    }
    @Test fun selectsUrfWhenItIsAdvertisedAndNoHigherPreferenceExists() {
        val profile = PrinterCapabilityProfile(documentFormats = setOf("image/urf"))
        assertEquals(PrintFormat.URF, IppPrintFormatSelector.select(profile, 1))
    }
    @Test fun resolutionMatcherHandlesDpiAndDpcm() {
        val dpi = PrinterCapabilityProfile(resolutions = setOf("300x300dpi"))
        val dpcm = PrinterCapabilityProfile(resolutions = setOf("118x118dpcm"))
        assertEquals(true, dpi.supportsResolution(300, 300))
        assertEquals(true, dpcm.supportsResolution(300, 300))
        assertEquals(false, dpi.supportsResolution(600, 600))
    }
}
