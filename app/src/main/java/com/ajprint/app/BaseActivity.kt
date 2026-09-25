package com.ajprint.app

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.ajprint.app.utils.LocaleHelper

abstract class BaseActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }
}
