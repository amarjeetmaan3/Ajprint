package com.ajprint.app

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class PrivacyPolicyActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = TextView(this).apply {
            text = getString(R.string.privacy_policy_body)
            textSize = 16f
            setTextColor(0xFF222222.toInt())
            setPadding(dp(20), dp(20), dp(20), dp(24))
            setLineSpacing(dp(4).toFloat(), 1f)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFF5F5F5.toInt())
            addView(TextView(this@PrivacyPolicyActivity).apply {
                text = getString(R.string.menu_privacy_policy)
                textSize = 26f
                setTextColor(0xFF123B67.toInt())
                setPadding(dp(20), dp(18), dp(20), dp(8))
            })
            addView(content)
        }
        setContentView(ScrollView(this).apply { addView(root) })
    }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
