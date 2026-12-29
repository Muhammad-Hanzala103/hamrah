// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.diagnostics

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.hamrah.prayer.R
import app.hamrah.prayer.ui.restartApp

/**
 * Shown when the app could not open twice in a row. Made of plain views and without the app's own
 * database, settings or design, so that it still opens when one of them is the problem.
 */
fun showRescue(activity: Activity) {
    val density = activity.resources.displayMetrics.density
    val space = (24 * density).toInt()
    val page = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(space, space * 3, space, space * 2)
    }
    fun text(value: String, size: Float) = page.addView(
        TextView(activity).apply {
            text = value
            textSize = size
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, space / 2)
        },
    )
    fun button(label: Int, action: () -> Unit) = page.addView(
        Button(activity).apply {
            setText(label)
            setOnClickListener { action() }
        },
        LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT),
    )
    text(activity.getString(R.string.rescue_title), 24f)
    text(activity.getString(R.string.rescue_text), 16f)
    button(R.string.rescue_again) {
        CrashLog.startedWell(activity)
        restartApp(activity)
    }
    button(R.string.rescue_share) { shareReport(activity) }
    text(CrashLog.report(activity), 11f)
    activity.setContentView(ScrollView(activity).apply { addView(page, MATCH_PARENT, WRAP_CONTENT) })
}

fun shareReport(activity: Activity) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, CrashLog.report(activity))
    activity.startActivity(Intent.createChooser(send, activity.getString(R.string.rescue_share)))
}