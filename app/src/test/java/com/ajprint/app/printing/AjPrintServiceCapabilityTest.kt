package com.ajprint.app.printing

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AjPrintServiceCapabilityTest {
    @Test fun acceptsExplicitPcl5LanguageTokens() {
        assertTrue(AjPrintService.supportsPcl5("PCL5"))
        assertTrue(AjPrintService.supportsPcl5("PCL5E"))
        assertTrue(AjPrintService.supportsPcl5("PCL5C"))
        assertTrue(AjPrintService.supportsPcl5("PCL,POSTSCRIPT"))
    }

    @Test fun rejectsPclXlOnlyAndUnknownOrEmptyCapabilities() {
        assertFalse(AjPrintService.supportsPcl5("PCLXL"))
        assertFalse(AjPrintService.supportsPcl5("PCL XL"))
        assertFalse(AjPrintService.supportsPcl5("PCL-XL"))
        assertTrue(AjPrintService.supportsPcl5("PCL5,PCLXL"))
        assertTrue(AjPrintService.supportsPcl5("PCL XL;PCL5C"))
        assertFalse(AjPrintService.supportsPcl5("POSTSCRIPT"))
        assertFalse(AjPrintService.supportsPcl5(""))
        assertFalse(AjPrintService.supportsPcl5("   "))
    }

    @Test fun doesNotTreatPcl5AsSubstringOfUnrelatedLanguage() {
        assertFalse(AjPrintService.supportsPcl5("NOTPCL5"))
        assertFalse(AjPrintService.supportsPcl5("PCL5-XL"))
    }
}