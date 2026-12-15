package com.ajprint.app.printing.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrinterLanguageDetectorTest {
    @Test fun rejectsBlankAndUnknownCommandSets() {
        assertFalse(PrinterLanguageDetector.supportsPcl5(""))
        assertFalse(PrinterLanguageDetector.supportsPcl5("UNKNOWN"))
    }

    @Test fun rejectsPclXlOnly() {
        assertFalse(PrinterLanguageDetector.supportsPcl5("PCLXL"))
        assertFalse(PrinterLanguageDetector.supportsPcl5("PCL XL"))
        assertFalse(PrinterLanguageDetector.supportsPcl5("PCL-XL"))
    }

    @Test fun acceptsPcl5TokensAndMixedCapabilities() {
        assertTrue(PrinterLanguageDetector.supportsPcl5("PCL5E"))
        assertTrue(PrinterLanguageDetector.supportsPcl5("PCL5C"))
        assertTrue(PrinterLanguageDetector.supportsPcl5("PCLXL,PCL5"))
        assertTrue(PrinterLanguageDetector.supportsPcl5("PCL XL; PCL 5C"))
    }
}
