package com.ajprint.app.printing.encoders

import com.ajprint.app.printing.core.PrintFormat
import com.ajprint.app.printing.core.PrinterCapabilityProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EncoderCapabilityTest {
    @Test fun tsplRequiresExplicitLanguageIdentification() {
        val encoder = TsplEncoder()
        assertFalse(encoder.canEncodeFor(PrinterCapabilityProfile()))
        assertTrue(encoder.canEncodeFor(PrinterCapabilityProfile(supportedLanguages = setOf("TSPL2"))))
        assertEquals(PrintFormat.TSPL, encoder.format)
    }

    @Test fun cpclRequiresExplicitLanguageIdentification() {
        val encoder = CpclEncoder()
        assertFalse(encoder.canEncodeFor(PrinterCapabilityProfile(supportedLanguages = setOf("ZPL"))))
        assertTrue(encoder.canEncodeFor(PrinterCapabilityProfile(supportedLanguages = setOf("CPCL"))))
    }

    @Test fun legacyLanguagesAreNotInferredFromGenericPcl() {
        val profile = PrinterCapabilityProfile(documentFormats = setOf("application/vnd.hp-pcl"))
        assertFalse(EpsonEscPEncoder().canEncodeFor(profile))
        assertFalse(IbmProPrinterEncoder().canEncodeFor(profile))
        assertFalse(HpGl2Encoder().canEncodeFor(profile))
    }

    @Test fun hpgl2NeedsExactCapability() {
        assertTrue(HpGl2Encoder().canEncodeFor(PrinterCapabilityProfile(supportedLanguages = setOf("HP-GL/2"))))
        assertFalse(HpGl2Encoder().canEncodeFor(PrinterCapabilityProfile(supportedLanguages = setOf("HPGL"))))
    }

    @Test fun xpsPassThroughRequiresAdvertisedMime() {
        val encoder = XpsPassthroughEncoder()
        assertTrue(encoder.canEncodeFor(PrinterCapabilityProfile(documentFormats = setOf("application/vnd.ms-xpsdocument"))))
        assertFalse(encoder.canEncodeFor(PrinterCapabilityProfile()))
    }

    @Test fun zplAndEplRequireExplicitLanguageIdentification() {
        assertTrue(ZplEncoder().canEncodeFor(PrinterCapabilityProfile(supportedLanguages = setOf("ZPL II"))))
        assertFalse(ZplEncoder().canEncodeFor(PrinterCapabilityProfile(supportedLanguages = setOf("PCL5"))))
        assertTrue(EplEncoder().canEncodeFor(PrinterCapabilityProfile(supportedLanguages = setOf("EPL2"))))
        assertFalse(EplEncoder().canEncodeFor(PrinterCapabilityProfile()))
    }

    @Test fun postScriptRequiresAdvertisedMime() {
        assertTrue(PostScriptEncoder().canEncodeFor(PrinterCapabilityProfile(documentFormats = setOf("application/postscript"))))
        assertFalse(PostScriptEncoder().canEncodeFor(PrinterCapabilityProfile()))
    }

    @Test fun registryRegistersOnlyImplementedEncoders() {
        val registry = DefaultEncoderRegistry.create()
        assertTrue(registry.implementedFormats().containsAll(setOf(
            PrintFormat.ESC_POS, PrintFormat.PCL5, PrintFormat.PWG_RASTER,
            PrintFormat.TSPL, PrintFormat.CPCL, PrintFormat.ESC_P, PrintFormat.IBM_PROPRINTER,
            PrintFormat.HPGL2, PrintFormat.XPS, PrintFormat.ZPL_II, PrintFormat.EPL, PrintFormat.POSTSCRIPT
        )))
    }
}
