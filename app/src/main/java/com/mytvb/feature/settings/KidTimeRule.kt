package com.mytvb.feature.settings

import android.content.Context
import android.util.TypedValue
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.mytvb.R
import com.mytvb.core.common.content.TeenModeTimer
import com.mytvb.feature.kids.KidDailyPolicy

internal val teenTimeMinutes = listOf(0, 1) + (10..120 step 10)

/** 每日限额复用休息计时的分钟档位，另保留更长的档位和设备原有的自定义值。 */
internal fun KidDailyPolicy.choicesFor(key: String): List<KidDailyPolicy> = when (key) {
    KEY_KID_DAILY_LIMIT -> (teenTimeMinutes + listOf(150, 180, 240, limitMinutes.coerceAtLeast(0)))
        .distinct().sorted().map { copy(limitMinutes = it) }
    KEY_KID_DAILY_MODE -> listOf(copy(countAll = false), copy(countAll = true))
    else -> error("Unknown daily setting: $key")
}

internal data class KidTimeRule(
    val watch: Int,
    val rest: Int,
    val daily: KidDailyPolicy = KidDailyPolicy(0)
) {
    val missingTitle get() = when {
        watch > 0 && rest <= 0 -> R.string.rest_time_limit
        rest > 0 && watch <= 0 -> R.string.watch_time_limit
        else -> null
    }

    val countingHint get() = when {
        daily.limitMinutes <= 0 -> null
        daily.countAll -> R.string.kid_daily_count_all_hint
        else -> R.string.kid_daily_playing_only_hint
    }

    private fun dailySummary(context: Context) = if (daily.limitMinutes > 0) {
        context.getString(R.string.kid_daily_limit_on, daily.limitMinutes)
    } else {
        context.getString(R.string.kid_daily_limit_off)
    }

    private fun breakSummary(context: Context) = when {
        watch > 0 && rest > 0 -> context.getString(R.string.kid_daily_break_on, watch, rest)
        else -> missingTitle?.let { context.getString(R.string.kid_daily_break_partial, context.getString(it)) }
            ?: context.getString(R.string.kid_daily_break_off)
    }

    fun summary(context: Context) = dailySummary(context) + "\n" + breakSummary(context)

    fun description(context: Context): String = listOfNotNull(
        dailySummary(context),
        countingHint?.let { context.getString(it) },
        breakSummary(context),
        context.getString(R.string.kid_explanation)
    ).joinToString("\n")

    fun confirm(context: Context, complete: (Int) -> Unit, enter: () -> Unit) {
        val builder = AlertDialog.Builder(context, R.style.KidDialogTheme)
            .setTitle(R.string.kid_mode)
            .setMessage(description(context))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.kid_enter) { _, _ -> enter() }
        missingTitle?.let { title ->
            builder.setNeutralButton(context.getString(R.string.kid_time_complete, context.getString(title))) { _, _ ->
                complete(title)
            }
        }
        // AppCompat 的消息正文直接指定了字号，独立调整它而不替换原生弹窗布局。
        builder.show().findViewById<TextView>(android.R.id.message)?.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px28))
            setLineSpacing(resources.getDimension(R.dimen.px8), 1f)
        }
    }

    companion object {
        fun current(daily: KidDailyPolicy) =
            KidTimeRule(TeenModeTimer.getWatchLimitMin(), TeenModeTimer.getRestLimitMin(), daily)
    }
}
