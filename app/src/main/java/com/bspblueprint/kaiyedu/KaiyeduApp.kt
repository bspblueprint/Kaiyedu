package com.bspblueprint.kaiyedu

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class KaiyeduApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
    }
}
