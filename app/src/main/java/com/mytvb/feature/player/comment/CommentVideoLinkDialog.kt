package com.mytvb.feature.player.comment

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AppCompatDialog
import androidx.appcompat.widget.AppCompatTextView
import com.mytvb.R
import com.mytvb.core.ui.base.DialogWindowFit
import com.mytvb.databinding.DialogCommentLinkBinding

/**
 * 评论内视频链接弹窗（issue#183）：触摸点击链接评论文字时弹出，列出该评论全部链接，
 * 点链接行直接跳转播放页。遥控菜单键直接跳第一个、不经此弹窗。
 * 面板保持在前，播放页叠加其上，返回即回列表。
 */
internal class CommentVideoLinkDialog(
    context: Context,
    private val links: List<VideoCommentLink>,
    private val liked: Boolean,
    private val onPlay: (String) -> Unit,
    private val onToggleLike: () -> Unit,
) : AppCompatDialog(context, R.style.DialogTheme) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = DialogCommentLinkBinding.inflate(layoutInflater)
        if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            DialogWindowFit.overlay(
                this, binding.root, context.resources.getDimensionPixelSize(R.dimen.px860),
                tag = "commentLinks"
            )
        } else {
            setContentView(binding.root)
            window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setLayout(
                    context.resources.getDimensionPixelSize(R.dimen.px740),
                    WindowManager.LayoutParams.WRAP_CONTENT,
                )
            }
            setCanceledOnTouchOutside(true)
        }
        links.forEach { link ->
            val row = layoutInflater.inflate(R.layout.cell_comment_link, binding.linkList, false)
            val rowText = row.findViewById<AppCompatTextView>(R.id.text_link)
            // 优先显示 jump_url 带的中文视频标题（官方同款），无标题退回 BV/av 号
            rowText.text = link.title?.takeIf { it.isNotBlank() } ?: link.id
            rowText.setOnClickListener {
                dismiss()
                onPlay(link.id)
            }
            binding.linkList.addView(row)
        }
        // 点赞/取消点赞选项：带链接评论的菜单键弹窗里与链接并列（issue#183）
        binding.buttonLike.text =
            context.getString(if (liked) R.string.comment_unlike_action else R.string.like)
        binding.buttonLike.setOnClickListener {
            dismiss()
            onToggleLike()
        }
        binding.buttonCancel.setOnClickListener { dismiss() }
        // 遥控默认落焦第一行（无链接时落取消钮）：弹窗多由触摸打开、此时处于 touch mode，
        // 普通 requestFocus 不生效，用 requestFocusFromTouch 强制落焦，遥控上下/OK 立即可用
        binding.linkList.post {
            val target = binding.linkList.getChildAt(0) ?: binding.buttonCancel
            target.requestFocusFromTouch()
        }
    }
}
