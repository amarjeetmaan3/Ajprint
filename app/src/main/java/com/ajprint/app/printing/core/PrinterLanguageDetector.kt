package com.ajprint.app.printing.core

/** Conservative detection of PCL 5 command-set tokens; PCL XL is never treated as PCL 5. */
object PrinterLanguageDetector {
    private val pcl5Tokens = setOf("PCL", "PCL5", "PCL5E", "PCL5C")

    fun supportsPcl5(commandSet: String): Boolean {
        if (commandSet.isBlank()) return false
        val normalized = commandSet.uppercase()
            .replace("PCL XL", "PCLXL")
            .replace("PCL-XL", "PCLXL")
            .replace("PCL 5", "PCL5")
        return normalized.split(Regex("[,;\\s]+")).any { it in pcl5Tokens }
    }
}
