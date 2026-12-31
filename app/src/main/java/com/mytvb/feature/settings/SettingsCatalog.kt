package com.mytvb.feature.settings

import android.content.Context
import android.os.Build
import com.mytvb.BuildConfig
import com.mytvb.R
import com.mytvb.core.common.media.VideoCodecSupport
import com.mytvb.core.common.update.UpdateStorage
import com.mytvb.feature.cast.NvaDevice
import com.mytvb.feature.category.CategoryTabPrefs
import com.mytvb.feature.home.FeedSourceSetting
import com.mytvb.feature.home.HomeTabPrefs
import com.mytvb.model.SettingModel
import com.mytvb.core.ui.base.UiCardSize
import com.mytvb.core.ui.base.UiOrientation
import com.mytvb.core.ui.base.UiTextScale
import com.mytvb.core.ui.base.UiScale
import com.mytvb.core.common.log.AppLog
import com.mytvb.core.ui.image.ImageLoader
import com.mytvb.core.ui.system.ScreenUtils
import com.mytvb.feature.player.settings.AfterPlayMode
import com.mytvb.feature.player.sponsor.SponsorCategoryPrefs
import com.mytvb.core.common.ext.localizedSettingLabel

internal data class QuickSetting(val key: String, val title: Int, val default: String, val description: Int = 0)

internal val quickSettings = listOf(
    QuickSetting(KEY_DEFAULT_START_PAGE, R.string.default_start_page, "热门"),
    QuickSetting(KEY_DEFAULT_VIDEO_QUALITY, R.string.default_video_quality, "1080P"),
    QuickSetting(KEY_SUBTITLE_DEFAULT_MODE, R.string.show_subtitle_default, "自动字幕"),
    QuickSetting(KEY_DM_SWITCH, R.string.dm_switch, "开"),
    QuickSetting(KEY_RESUME_PLAYBACK, R.string.resume_playback, "开启"),
    QuickSetting(KEY_BACKGROUND_PLAYBACK, R.string.background_playback, "关", R.string.background_playback_desc)
)

internal fun quickGroup(items: Map<String, SettingModel>) =
    SettingGroup(R.string.quick_settings, quickSettings.map { items.getValue(it.key) })

/** 每次创建设置页时构造一份模型，常用入口和原分类共用同一条目。 */
internal class SettingsCatalog(
    private val context: Context,
    shortcutCountLabel: String,
    currentLanguageDisplay: String,
    controlBarOrderLabel: String,
    wakeFocusLabel: String,
    buildWindowMetricsValue: String
) {
    private val commonGroups: List<SettingGroup>
    private val displayGroups: List<SettingGroup>
    private val playerGroups: List<SettingGroup>
    private val playerUiGroups: List<SettingGroup>
    private val dmGroups: List<SettingGroup>
    private val tvGroups: List<SettingGroup>
    private val teenGroups: List<SettingGroup>
    private val aboutGroups: List<SettingGroup>
    private val quickGroups: List<SettingGroup>
    val items: Map<String, SettingModel>

    private fun quick(key: String): SettingModel {
        val spec = quickSettings.single { it.key == key }
        return stored(spec.key, spec.title, spec.default, spec.description)
    }

    /** 构造存储型条目：value=稳定存储值，info=本地化显示文案；descRes 可选说明小字。 */
    private fun stored(key: String, titleRes: Int, defaultStored: String, descRes: Int = 0): SettingModel =
        SettingModel(key, context.getString(titleRes), context.localizedSettingLabel(defaultStored), value = defaultStored).also {
            if (descRes != 0) it.description = context.getString(descRes)
        }

    /** 构造动作/信息型条目：无存储值，info 直接展示；descRes 可选说明小字。 */
    private fun plain(key: String, titleRes: Int, info: String = "", descRes: Int = 0): SettingModel =
        SettingModel(key, context.getString(titleRes), info).also {
            if (descRes != 0) it.description = context.getString(descRes)
        }

    init {
        // 通用：浏览与投屏 / 交互 / 网络与账号 / 存储
        commonGroups = listOf(
            SettingGroup(R.string.setting_group_browse, listOf(
                stored(KEY_HOME_FEED_SOURCE, R.string.home_feed_source, FeedSourceSetting.DEFAULT),
                stored(KEY_HOT_FEED_SOURCE, R.string.hot_feed_source, FeedSourceSetting.DEFAULT),
                // CCTV 相关条目已归入「电视直播」分类（tvGroups）
                // 投屏开关默认值直接读 cast 自有存储（不进 appSettings，冷启动即可读），
                // 因此无需在 applyStored 段恢复
                stored(KEY_CAST_RECEIVE, R.string.cast_receive, NvaDevice.receiveEnabledStored(context)),
                plain(KEY_CAST_DEVICE_NAME, R.string.cast_device_name, NvaDevice.displayName(context))
            )),
            SettingGroup(R.string.setting_group_interact, listOf(
                stored(KEY_EDGE_TAB_SWITCH, R.string.edge_tab_switch, "关"),
                // 焦点自动切换（issue#161）：开=焦点移到侧栏/首页页签/设置分类上停留即切页（默认关）
                stored(KEY_FOCUS_AUTO_SWITCH, R.string.focus_auto_switch, "关", R.string.focus_auto_switch_desc),
                // 退出二次确认（issue#118）：开=双击 BACK 才退出播放页/应用（默认）；关=单次直接退
                stored(KEY_EXIT_DOUBLE_CONFIRM, R.string.exit_double_confirm, "开"),
                stored(KEY_GIVE_COIN_NUMBER, R.string.give_coin_number, "2"),
                // 投币同时点赞（issue#140）：开=投币成功且未点赞时顺手点赞（官方默认行为）
                stored(KEY_COIN_ALSO_LIKE, R.string.coin_also_like, "开"),
                // 自定义播放快捷键（issue#116）：数字键等绑定点赞/三连/各类开关，点击管理绑定
                plain(KEY_PLAYER_SHORTCUTS, R.string.shortcut_setting, shortcutCountLabel)
            )),
            SettingGroup(R.string.setting_group_network, listOf(
                stored(KEY_IPV4_ONLY, R.string.ipv4_only, "开"),
                stored(KEY_CDN_HEALTH_ROUTING, R.string.cdn_health_routing, "开"),
                plain(KEY_RISK_CONTROL, R.string.risk_control_verify, context.getString(R.string.risk_status_none))
            )),
            SettingGroup(R.string.setting_group_storage, listOf(
                plain(KEY_CLEAR_CACHE, R.string.clear_cache, "0.0kb"),
                stored(KEY_CACHE_LIMIT, R.string.cache_limit, "200 MB"),
                stored(KEY_MEDIA_CACHE_WRITE, R.string.media_cache_write, "关", R.string.media_cache_write_desc)
            ))
        )

        // 显示：外观 / 页面显示 / 缩放与图片
        displayGroups = listOf(
            SettingGroup(R.string.setting_group_appearance, listOf(
                stored(KEY_THEME, R.string.theme, "黑色"),
                plain(KEY_UI_LANGUAGE, R.string.ui_language, currentLanguageDisplay),
                stored(UiOrientation.KEY_SCREEN_ORIENTATION, R.string.screen_orientation, UiOrientation.VALUE_LANDSCAPE)
            )),
            // 页面级显示开关（原通用·浏览与入口组迁入：除来源/投屏外均属「显示什么」）
            SettingGroup(R.string.setting_group_pages, listOf(
                quick(KEY_DEFAULT_START_PAGE),
                // 动态页左栏 UP 主排序（issue#142）：默认=关注顺序，最常访问=按访问频次
                stored(KEY_DYNAMIC_UP_SORT, R.string.dynamic_up_sort, "默认"),
                // 首页页签：显示哪些、什么顺序（历史/稍后观看/收藏固定为候选页签）
                // issue#159：加小字说明引导发现——隐藏后仍可在「我的」页打开
                plain(
                    KEY_HOME_TABS,
                    R.string.home_tabs_display,
                    HomeTabPrefs.summaryText(context),
                    descRes = R.string.home_tabs_desc
                ),
                // 侧栏「我的」入口开关（issue#147 后续，默认关，保持「我的」入口常隐现状）
                // issue#159：加小字说明与「首页页签」的关系（隐藏页签从「我的」页可达）
                stored(KEY_ME_ENTRY, R.string.me_entry_visible, "关", descRes = R.string.me_entry_desc),
                // 打开方式：点卡片直接播放 / 先进详情页
                stored(KEY_SHOW_VIDEO_DETAIL, R.string.show_video_detail_page, "关"),
                // 分类页顶部分区 tab 按需显示（issue#117），默认全部
                plain(
                    KEY_CATEGORY_TABS,
                    R.string.category_tabs_display,
                    CategoryTabPrefs.summaryText(context, CategoryTabPrefs.allCategories(context))
                )
            )),
            SettingGroup(R.string.setting_group_scale, listOf(
                stored(UiScale.KEY_UI_SCALE, R.string.ui_scale, "100"),
                stored(UiTextScale.KEY_UI_TEXT_SCALE, R.string.ui_text_size, "标准"),
                stored(UiCardSize.KEY_UI_CARD_SIZE, R.string.ui_card_size, "标准"),
                // 未手动设置过时实际生效档位由设备内存决定（ImageLoader.deviceDefaultImageQualityLevel），
                // 默认显示必须与之一致，否则出现「显示中尺寸、实际低尺寸」的错位
                stored(
                    KEY_IMAGE_QUALITY,
                    R.string.image_quality,
                    if (ImageLoader.deviceDefaultImageQualityLevel() == 0) "低尺寸" else "中尺寸"
                )
            ))
        )

        // 播放：画质与解码 / 音质与倍速 / 播放行为
        playerGroups = listOf(
            SettingGroup(R.string.setting_group_quality, listOf(
                quick(KEY_DEFAULT_VIDEO_QUALITY),
                stored(KEY_SEAMLESS_QUALITY_SWITCH, R.string.seamless_quality_switch, "开"),
                stored(KEY_VIDEO_CODEC, R.string.video_codec, VideoCodecSupport.defaultPreferredCodec(context).name),
                stored(KEY_SOFTWARE_VIDEO_DECODER, R.string.software_video_decoder, "关")
            )),
            SettingGroup(R.string.setting_group_audio, listOf(
                stored(KEY_DEFAULT_AUDIO_TRACK, R.string.default_audio_track, "192kbps"),
                stored(KEY_AUDIO_BALANCE, R.string.audio_balance, "中"),
                stored(KEY_DEFAULT_PLAY_SPEED, R.string.default_play_speed, "1.0"),
                stored(KEY_MUSIC_ZONE_NORMAL_SPEED, R.string.music_zone_normal_speed, "关")
            )),
            SettingGroup(R.string.setting_group_play_behavior, listOf(
                quick(KEY_RESUME_PLAYBACK),
                stored(KEY_SKIP_OFFICIAL_OP_ED, R.string.skip_official_op_ed, "开"),
                stored(KEY_AFTER_PLAY, R.string.after_play, AfterPlayMode.DEFAULT.settingValue),
                // 连播提醒卡（issue#149）：关闭后片尾不弹「即将播放」提醒，播完直接连播下一集
                stored(KEY_AUTO_NEXT_REMINDER, R.string.auto_next_reminder, "开", R.string.auto_next_reminder_desc),
                stored(KEY_PLAY_FINISH_EXIT_PLAYER, R.string.play_finish_exit_player, "开"),
                // 后台播放：开=切后台继续出声（媒体会话前台服务托管），关=切后台暂停
                quick(KEY_BACKGROUND_PLAYBACK),
                // 抖音模式是播放器内遥控上下切视频，从「通用·交互」归入播放行为
                stored(KEY_DOUYIN_MODE, R.string.douyin_mode, "关"),
                // 评论面板分屏（issue#150 建议）：打开评论面板时视频缩小到左侧，边看边读评论
                stored(KEY_COMMENT_SPLITSCREEN, R.string.comment_splitscreen_title, "关")
            )),
            // 空降助手：总开关 + 逐类跳过开关（默认总开关开，跳过类型只开赞助/恰饭，其余默认关）
            SettingGroup(R.string.setting_group_sponsor_skip, listOf(
                stored(KEY_SPONSOR_BLOCK_ENABLED, R.string.sponsor_block, "开"),
                *SponsorCategoryPrefs.OPTIONS.map { option ->
                    stored(option.key, option.titleRes, SponsorCategoryPrefs.defaultStored(option))
                }.toTypedArray(),
                // 自定义服务器地址 + 手机扫码配置（issue#193）：内置主备全挂时有处可去
                plain(KEY_SPONSOR_CUSTOM_SERVER, R.string.sponsor_custom_server,
                    descRes = R.string.sponsor_custom_server_desc),
                plain(KEY_SPONSOR_QR_CONFIG, R.string.sponsor_qr_config,
                    descRes = R.string.sponsor_qr_config_desc)
            ))
        )

        // 播放界面：字幕 / 进度与信息 / 控制栏按钮
        playerUiGroups = listOf(
            SettingGroup(R.string.setting_group_subtitle, listOf(
                quick(KEY_SUBTITLE_DEFAULT_MODE),
                stored(KEY_SUBTITLE_TEXT_SIZE, R.string.subtitle_text_size, "45")
            )),
            SettingGroup(R.string.setting_group_progress, listOf(
                stored(KEY_SHOW_BOTTOM_PROGRESS_BAR, R.string.show_bottom_progress_bar, "关"),
                stored(KEY_SHOW_CHAPTER_BAR, R.string.show_chapter_bar, "关"),
                stored(KEY_SHOW_ONLINE_WATCHING, R.string.show_online_watching, "开"),
                stored(KEY_SHOW_LIVE_SUPER_CHAT, R.string.show_live_super_chat, "开"),
                stored(KEY_SHOW_ALWAYS_ON_CLOCK, R.string.show_always_on_clock, "关")
            )),
            SettingGroup(R.string.setting_group_controls, listOf(
                stored(KEY_SHOW_NEXT_PREVIOUS, R.string.show_next_previous, "关"),
                stored(KEY_SHOW_PLAY_SPEED_BUTTON, R.string.show_play_speed_button, "关"),
                stored(KEY_SHOW_PLAYBACK_RATE, R.string.show_playback_rate, "关"),
                // 控制条按钮排序（issue#144 建议）：点击进管理弹窗调整按钮相对顺序
                plain(KEY_CONTROL_BAR_ORDER, R.string.control_bar_order_title, controlBarOrderLabel),
                // 控制条唤醒焦点落点（issue#150 建议）：控制栏隐藏时按键唤醒的初始焦点按钮
                stored(KEY_PLAYER_WAKE_FOCUS, R.string.player_wake_focus_title, wakeFocusLabel)
            ))
        )

        // 弹幕：开关 / 样式 / 显示区域 / 过滤
        dmGroups = listOf(
            SettingGroup(R.string.setting_group_dm_switch, listOf(
                quick(KEY_DM_SWITCH),
                stored(KEY_SHOW_DM_SWITCH, R.string.show_dm_switch, "关")
            )),
            SettingGroup(R.string.setting_group_dm_style, listOf(
                stored(KEY_DM_TEXT_SIZE, R.string.dm_text_size, "40"),
                stored(KEY_DM_ALPHA, R.string.dm_alpha, "1.0"),
                stored(KEY_DM_TRACK_SPACING, R.string.dm_track_spacing, "标准"),
                stored(KEY_DM_SPEED, R.string.dm_speed, "4"),
                stored(KEY_DM_ALLOW_VIP_COLORFUL_DM, R.string.allow_vip_colorful_dm, "开")
            )),
            SettingGroup(R.string.setting_group_dm_area, listOf(
                stored(KEY_DM_SCREEN_AREA, R.string.dm_screen_area, "1/2"),
                stored(KEY_DM_ALLOW_TOP, R.string.dm_allow_top, "关"),
                stored(KEY_DM_ALLOW_BOTTOM, R.string.dm_allow_bottom, "关")
            )),
            SettingGroup(R.string.setting_group_dm_filter, listOf(
                stored(KEY_DM_SMART_SHIELD, R.string.dm_smart_shield, "关"),
                stored(KEY_DM_FILTER_WEIGHT, R.string.dm_filter_weight, "关"),
                stored(KEY_DM_MERGE_DUPLICATE, R.string.dm_merge_duplicate, "开"),
                stored(KEY_DM_BLOCK_LOTTERY, R.string.dm_block_lottery, "关")
            ))
        )

        // 电视直播：CCTV 直播（入口/极速模式/X5 内核）/ B站直播入口 / CCTV 影视
        // X5 内核只服务于直播 WebView 路径（极速模式关闭时的兜底，以及央视频超清组整页播放），
        // 因此从「关于·组件与诊断」归入本分类，与极速模式放一组形成语义衔接。
        // B站「直播入口」从「显示·页面显示」归入本组（2026-11-24），排在 CCTV 三项之后，
        // 不隔断 CCTV 主开关与极速模式/X5 的从属关系。
        tvGroups = listOf(
            SettingGroup(R.string.setting_group_tv_live, listOf(
                stored(KEY_CCTV_LIVE_ENTRY, R.string.cctv_live, "关"),
                stored(KEY_CCTV_NATIVE_LIVE, R.string.cctv_native_live, "开"),
                plain(KEY_X5_CORE, R.string.x5_core_replace, context.getString(R.string.x5_status_not_installed)),
                stored(KEY_LIVE_ENTRY, R.string.live_entry, "关")
            )),
            SettingGroup(R.string.setting_group_radio, listOf(
                stored(KEY_RADIO_ENTRY, R.string.radio_entry, "关", R.string.radio_entry_desc)
            )),
            SettingGroup(R.string.setting_group_tv_vod, listOf(
                stored(KEY_CCTV_VOD_ENTRY, R.string.cctv_vod, "关"),
                stored(KEY_CCTV_NATIVE_VOD, R.string.cctv_native_vod, "开")
            )),
            SettingGroup(R.string.setting_group_hongguo, listOf(
                stored(KEY_HONGGUO_ENTRY, R.string.hongguo_entry, "关"),
                stored(KEY_HONGGUO_RECOMMEND_GENDER, R.string.hongguo_recommend_gender, "不限"),
                stored(KEY_HONGGUO_SEARCH_SOURCE, R.string.hongguo_search_source, "App"),
                stored(KEY_HONGGUO_QUALITY, R.string.default_video_quality, "默认")
            ))
        )

        // 少儿模式的每日限额独立于青少年的定时休息。
        teenGroups = listOf(
            SettingGroup(R.string.kid_mode, listOf(
                plain(KEY_KID_FEED, R.string.kid_enter, descRes = R.string.kid_explanation),
                plain(KEY_FAMILY_PIN, R.string.family_pin_title, descRes = R.string.family_pin_hint),
                plain(
                    KEY_KID_DAILY_LIMIT, R.string.kid_daily_limit_title,
                    context.getString(R.string.setting_value_unlimited), R.string.kid_daily_limit_hint
                ),
                plain(KEY_KID_DAILY_MODE, R.string.kid_daily_mode_title, descRes = R.string.kid_daily_mode_hint)
            )),
            SettingGroup(R.string.setting_group_teen_time, listOf(
                stored(KEY_MINOR_PROTECTION, R.string.minor_protection, "开"),
                plain(
                    KEY_WATCH_TIME_LIMIT, R.string.watch_time_limit,
                    context.getString(R.string.setting_value_unlimited), R.string.kid_daily_break_hint
                ),
                plain(KEY_REST_TIME_LIMIT, R.string.rest_time_limit, context.getString(R.string.setting_value_unlimited))
            )),
            SettingGroup(R.string.setting_group_teen_psas, listOf(
                stored(KEY_PSAS_ENABLED, R.string.psas_enabled, "关"),
                plain(KEY_PSAS_INTERVAL, R.string.psas_interval, context.getString(R.string.setting_minutes_format, 20))
            ))
        )

        // 关于：应用 / 组件与诊断 / 设备信息
        aboutGroups = listOf(
            SettingGroup(R.string.setting_group_about_app, listOf(
                plain(KEY_APP_VERSION, R.string.app_version, BuildConfig.VERSION_NAME),
                plain(KEY_CHECK_UPDATE, R.string.check_update, context.getString(R.string.update_click_to_check)),
                stored(KEY_STARTUP_UPDATE_CHECK, R.string.startup_update_check, "关"),
                // 更新包保存位置（issue#129）：/data 被厂商加密或余量不足的电视可改存 U 盘
                stored(
                    KEY_UPDATE_SAVE_LOCATION,
                    R.string.update_save_location,
                    UpdateStorage.currentChoice(context)
                )
                // 使用技巧入口暂时屏蔽,弹窗实现保留(showUsageTipsDialog),放开加回:
                // plain(KEY_USAGE_TIPS, R.string.usage_tips)
            )),
            SettingGroup(R.string.setting_group_diagnostics, listOf(
                // X5 内核已归入「电视直播」分类（只服务于直播 WebView 路径）
                plain(KEY_LOG_RECORD, R.string.log_record, context.getString(if (AppLog.isEnabled) R.string.on else R.string.off)),
                plain(KEY_LAN_LOG, R.string.lan_log)
            )),
            SettingGroup(R.string.device_info, listOf(
                plain(KEY_DEVICE_MODEL, R.string.device_model, Build.MODEL),
                plain(KEY_SYSTEM_VERSION, R.string.system_version, "Android ${Build.VERSION.RELEASE}"),
                plain(KEY_SDK_VERSION, R.string.sdk_version, Build.VERSION.SDK_INT.toString()),
                plain(KEY_CPU_ABI, R.string.cpu_arch, Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"),
                plain(KEY_SCREEN_RESOLUTION, R.string.screen_resolution, ScreenUtils.getRealScreenInfo(context).toString()),
                plain(KEY_WINDOW_METRICS, R.string.window_metrics, buildWindowMetricsValue),
                plain(KEY_CODEC, R.string.hardware_decode, ""),
                plain(KEY_CODEC_INFO, R.string.codec_info, "")
            ))
        )

        items = (CATEGORY_COMMON..CATEGORY_ABOUT).flatMap(::groupsOf)
            .flatMap { it.items }.associateBy { it.key }
        quickGroups = listOf(quickGroup(items))
    }

    fun groupsOf(category: Int): List<SettingGroup> = when (category) {
        CATEGORY_QUICK -> quickGroups
        CATEGORY_COMMON -> commonGroups
        CATEGORY_DISPLAY -> displayGroups
        CATEGORY_PLAY -> playerGroups
        CATEGORY_PLAYER_UI -> playerUiGroups
        CATEGORY_DM -> dmGroups
        CATEGORY_TV -> tvGroups
        CATEGORY_TEEN -> teenGroups
        else -> aboutGroups
    }
}
