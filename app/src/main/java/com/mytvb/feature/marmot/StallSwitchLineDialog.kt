package com.mytvb.feature.marmot

import android.app.Activity
import android.content.res.Configuration
import com.mytvb.ui.dialog.buildTvConfirmation
import com.mytvb.R
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatDialog
import com.mytvb.core.ui.base.DialogWindowFit
import com.mytvb.core.ui.base.ScaledTextView
import com.mytvb.core.ui.base.UiScale
import com.mytvb.core.ui.video.resolveThemedTextColor

/** 构建换线确认弹窗（双按钮确认弹窗，与更新确认弹窗同款纯代码结构 + 窗口适配）。 */
internal fun Activity.buildStallSwitchLineDialog(
    targetLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
): AppCompatDialog {
    UiScale.ensureApplied(resources)
    if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        return buildTvConfirmation(
            title = getString(R.string.marmot_stall_switch_line_title),
            message = getString(R.string.marmot_stall_switch_line_prompt, targetLabel),
            confirmLabel = getString(R.string.marmot_stall_switch_line_confirm),
            tag = "stallSwitchLine"
        ) { onConfirm() }.apply { setOnDismissListener { onDismiss() } }
    }
    val px40 = resources.getDimensionPixelSize(R.dimen.px40)
    val px35 = resources.getDimensionPixelSize(R.dimen.px35)
    val px20 = resources.getDimensionPixelSize(R.dimen.px20)
    val px18 = resources.getDimensionPixelSize(R.dimen.px18)
    val px16 = resources.getDimensionPixelSize(R.dimen.px16)
    val px14 = resources.getDimensionPixelSize(R.dimen.px14)
    val px10 = resources.getDimensionPixelSize(R.dimen.px10)
    val textColor = resolveThemedTextColor(this, android.R.attr.textColorPrimary, 0xFFEEEEEE.toInt())
    val dialog = AppCompatDialog(this, R.style.DialogTheme)
    dialog.setCanceledOnTouchOutside(true)
    dialog.setOnDismissListener { onDismiss() }
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.dialog_background)
        isClickable = true
        setOnClickListener { dialog.dismiss() }
    }
    root.addView(ScaledTextView(this).apply {
        text = getString(R.string.marmot_stall_switch_line_title)
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px36))
        setTypeface(null, android.graphics.Typeface.BOLD)
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.setMargins(px40, px35, px40, px20)
        layoutParams = lp
    })
    root.addView(View(this).apply {
        setBackgroundColor(0x1FFFFFFF)
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            resources.getDimensionPixelSize(R.dimen.px2)
        )
        lp.setMargins(px18, 0, px18, 0)
        layoutParams = lp
    })
    root.addView(ScaledTextView(this).apply {
        text = getString(R.string.marmot_stall_switch_line_prompt, targetLabel)
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px30))
        setLineSpacing(resources.getDimension(R.dimen.px6), 1f)
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.setMargins(px40, px20, px40, 0)
        layoutParams = lp
    })
    val actionContainer = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.setMargins(px18, px20, px18, px18)
        layoutParams = lp
    }
    // 「取消」安全侧 + 「切换线路」主操作；确认走 fallbackToNextLine（含链尾回 hd 兜底）
    listOf(
        getString(R.string.cancel) to { dialog.dismiss() },
        getString(R.string.marmot_stall_switch_line_confirm) to {
            dialog.dismiss()
            onConfirm()
        }
    ).forEach { (text, action) ->
        val button = ScaledTextView(this).apply {
            this.text = text
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px32))
            setPadding(px16, px14, px16, px14)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
            setBackgroundResource(R.drawable.bg_dialog_button)
        }
        actionContainer.addView(
            button,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(px10, 0, px10, 0) }
        )
    }
    root.addView(actionContainer)
    DialogWindowFit.overlay(
        dialog,
        DialogWindowFit.wrapContentInScroll(this, root),
        resources.getDimensionPixelSize(R.dimen.px800),
        tag = "stallSwitchLine"
    )
    // TV 弹窗惯例显式落焦点（UpdateFlowDialog 同款 post 等首次布局）：
    // 默认落「切换线路」主操作，OK 键一下即换；取消是退路
    dialog.setOnShowListener {
        root.post {
            (actionContainer.getChildAt(1) as? View)?.requestFocus()
        }
    }
    return dialog
}
