package com.mytvb.feature.settings

import android.content.Context
import androidx.appcompat.app.AlertDialog
import com.mytvb.R
import com.mytvb.core.common.content.TeenModeTimer

internal data class KidTimeRule(val watch: Int, val rest: Int) {
    val missingTitle get() = when {
        watch > 0 && rest <= 0 -> R.string.rest_time_limit
        rest > 0 && watch <= 0 -> R.string.watch_time_limit
        else -> null
    }

    fun description(context: Context): String {
        val summary = when {
            watch > 0 && rest > 0 -> context.getString(R.string.kid_time_on, watch, rest)
            else -> missingTitle?.let { context.getString(R.string.kid_time_partial, context.getString(it)) }
                ?: context.getString(R.string.kid_time_off)
        }
        return summary + "\n" + context.getString(R.string.kid_explanation)
    }

    fun confirm(context: Context, complete: (Int) -> Unit, enter: () -> Unit) {
        val builder = AlertDialog.Builder(context)
            .setTitle(R.string.kid_mode)
            .setMessage(description(context))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.kid_enter) { _, _ -> enter() }
        missingTitle?.let { title ->
            builder.setNeutralButton(context.getString(R.string.kid_time_complete, context.getString(title))) { _, _ ->
                complete(title)
            }
        }
        builder.show()
    }

    companion object {
        fun current() = KidTimeRule(TeenModeTimer.getWatchLimitMin(), TeenModeTimer.getRestLimitMin())
    }
}
