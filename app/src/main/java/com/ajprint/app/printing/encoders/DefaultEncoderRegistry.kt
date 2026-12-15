package com.ajprint.app.printing.encoders

import com.ajprint.app.printing.core.PrintEncoderRegistry

/** Encoders that are implemented in AJ Print and may be explicitly selected. */
object DefaultEncoderRegistry {
    fun create(): PrintEncoderRegistry = PrintEncoderRegistry().apply {
        register(EscPosRasterPrintEncoder())
        register(Pcl5RasterPrintEncoder())
        register(PwgRasterEncoder())
        register(UrfRasterEncoder())
        register(TsplEncoder())
        register(CpclEncoder())
        register(EpsonEscPEncoder())
        register(IbmProPrinterEncoder())
        register(HpGl2Encoder())
        register(XpsPassthroughEncoder())
        register(ZplEncoder())
        register(EplEncoder())
        register(PostScriptEncoder())
    }
}
