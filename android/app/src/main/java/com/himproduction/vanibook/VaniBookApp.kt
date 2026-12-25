package com.himproduction.vanibook

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class VaniBookApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
    }
}
