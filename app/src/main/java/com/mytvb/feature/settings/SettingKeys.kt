package com.mytvb.feature.settings

import com.mytvb.core.common.update.UpdateStorage
import com.mytvb.feature.home.FeedSourceSetting
import com.mytvb.core.ui.focus.EdgeTabSwitch
import com.mytvb.core.ui.focus.FocusAutoSwitch
import com.mytvb.core.common.settings.ExitDoubleConfirm
import com.mytvb.feature.player.comment.CommentSplitscreenStore
import com.mytvb.feature.player.controlbar.PlayerWakeFocusStore
import com.mytvb.feature.player.settings.PlayerSettingsStore

internal const val CATEGORY_QUICK = 0
internal const val CATEGORY_COMMON = 1
internal const val CATEGORY_DISPLAY = 2
internal const val CATEGORY_PLAY = 3
internal const val CATEGORY_PLAYER_UI = 4
internal const val CATEGORY_DM = 5
internal const val CATEGORY_TV = 6
internal const val CATEGORY_TEEN = 7
internal const val CATEGORY_ABOUT = 8

internal const val KEY_CACHE_LIMIT = "cache_limit"
internal const val KEY_MEDIA_CACHE_WRITE = "media_cache_write"
internal const val KEY_DEFAULT_START_PAGE = "default_start_page"
// 动态页 UP 主列表排序（issue#142）：存储值「默认」=关注顺序，「最常访问」=order_type=attention
// 与 DynamicViewModel.KEY_DYNAMIC_UP_SORT 同键
internal const val KEY_DYNAMIC_UP_SORT = "dynamic_up_sort"
// 与 FeedSourceSetting 同键（存储值「APP端/网页端」），首页推荐/热门数据来源
internal const val KEY_HOME_FEED_SOURCE = FeedSourceSetting.KEY_HOME_FEED_SOURCE
internal const val KEY_HOT_FEED_SOURCE = FeedSourceSetting.KEY_HOT_FEED_SOURCE
internal const val KEY_IMAGE_QUALITY = "image_quality"
internal const val KEY_THEME = "theme"
internal const val KEY_LIVE_ENTRY = "live_entry"
// 首页页签（动作型条目）：弹窗里调整显示/隐藏与顺序，落 HomeTabPrefs.KEY
internal const val KEY_HOME_TABS = "action_home_tabs"
// 与 EdgeTabSwitch 同键（存储值"开/关"），默认开：卡片左右移到列表边缘切换顶部 tab
internal const val KEY_EDGE_TAB_SWITCH = EdgeTabSwitch.KEY
// 与 FocusAutoSwitch 同键（存储值"开/关"），默认关：焦点移到侧栏/页签/设置分类上停留即切换（issue#161）
internal const val KEY_FOCUS_AUTO_SWITCH = FocusAutoSwitch.KEY
// 与 ExitDoubleConfirm.KEY 同键（存储值"开/关"），默认开：双击 BACK 才退出播放/应用。
internal const val KEY_EXIT_DOUBLE_CONFIRM = ExitDoubleConfirm.KEY
// 自定义播放快捷键（issue#116）：动作型条目（非 DataStore 开关），显示值=已绑定数
internal const val KEY_PLAYER_SHORTCUTS = "action_player_shortcuts"
// 控制条按钮排序（issue#144 建议）：动作型条目，显示值=默认/自定义
internal const val KEY_CONTROL_BAR_ORDER = "action_control_bar_order"
// 控制条唤醒焦点落点（issue#150 建议）：存储值=ControlBarButton 显示名，
// 与 PlayerWakeFocusStore.STORE_KEY 同键；空=默认落播放/暂停
internal const val KEY_PLAYER_WAKE_FOCUS = PlayerWakeFocusStore.STORE_KEY
internal const val KEY_CCTV_LIVE_ENTRY = "cctv_live_entry"
// 广播入口开关（存储值"开/关"，默认关）：开启后侧栏出现广播按钮，进入网络收音机页
internal const val KEY_RADIO_ENTRY = "radio_entry"
internal const val KEY_CCTV_VOD_ENTRY = "cctv_vod_entry"
// 红果短剧入口开关（存储值"开/关"，默认关）：开启后侧栏功能区出现红果按钮；
// 红果账号/设备身份与 B 站完全隔离（独立 DataStore + 独立网络栈）
internal const val KEY_HONGGUO_ENTRY = "hongguo_entry"
// 侧栏「我的」入口开关（issue#147 后续，存储值"开/关"，默认关；与 MainActivity
// applyMeEntryVisibility 同键）：历史/稍后观看/收藏已固定并入首页页签，本开关供需要「我的」页的用户
internal const val KEY_ME_ENTRY = "me_entry_visible"
// 红果推荐受众（存储值"不限/男频/女频"，默认不限；对照 HGTV recommendGender）：
// 推荐流首拉注入 gender 筛选面板，设置后下次进推荐生效
internal const val KEY_HONGGUO_RECOMMEND_GENDER = "hongguo_recommend_gender"
// 红果搜索源（存储值"App/官网"，默认 App）：官网=hongguoduanju.com 免登录接口；
// App 源三次失败自动回退官网（HGTV 同款兜底）
internal const val KEY_HONGGUO_SEARCH_SOURCE = "hongguo_search_source"
// 红果默认画质（存储值"默认/1080P/720P/540P/480P"，默认"默认"= 最高档；
// 数字档位就近匹配，播放 UI 可按集临时切换不受此默认限制）
internal const val KEY_HONGGUO_QUALITY = "hongguo_quality"
// CCTV直播极速模式开关（issue#106 阶段二，显示名「直播极速模式」）：
// vdn 直调+H5e 原生解密+ExoPlayer，关闭后回退 WebView 自构 HTML 老路径（X5 内核即在该路径生效）。默认开。
internal const val KEY_CCTV_NATIVE_LIVE = "cctv_native_live"
// CCTV影视极速模式开关（显示名「影视极速模式」）：getHttpVideoInfo h5e 流直连+
// H5e 原生解密（同 wasm 的 jsdecVOD 入口系列），关闭后回退官方页 WebView。默认开。
internal const val KEY_CCTV_NATIVE_VOD = "cctv_native_vod"
internal const val KEY_CAST_RECEIVE = "cast_receive"
internal const val KEY_CAST_DEVICE_NAME = "cast_device_name"
internal const val KEY_KID_FEED = "kid_feed"
internal const val KEY_FAMILY_PIN = "action_family_pin"
// 以下两项只用于设置页定位，持久化统一交给 KidDailyPolicy。
internal const val KEY_KID_DAILY_LIMIT = "action_kid_daily_limit"
internal const val KEY_KID_DAILY_MODE = "action_kid_daily_mode"
internal val kidSettingKeys = setOf(KEY_KID_FEED, KEY_FAMILY_PIN, KEY_KID_DAILY_LIMIT, KEY_KID_DAILY_MODE)
internal const val KEY_MINOR_PROTECTION = "minor_protection"
internal const val KEY_WATCH_TIME_LIMIT = "teen_watch_limit_min"
internal const val KEY_REST_TIME_LIMIT = "teen_rest_limit_min"
internal const val KEY_PSAS_ENABLED = "teen_psas_enabled"
internal const val KEY_PSAS_INTERVAL = "teen_psas_interval_min"
internal val protectedSettingKeys = kidSettingKeys + setOf(
    KEY_MINOR_PROTECTION, KEY_WATCH_TIME_LIMIT, KEY_REST_TIME_LIMIT, KEY_PSAS_ENABLED, KEY_PSAS_INTERVAL
)
internal const val KEY_DEFAULT_VIDEO_QUALITY = "default_video_quality"
internal const val KEY_DEFAULT_AUDIO_TRACK = "default_audio_track"
internal const val KEY_DEFAULT_PLAY_SPEED = "default_play_speed"
internal const val KEY_AFTER_PLAY = "after_play"
// 连播提醒卡（issue#149）：与 PlayerSettingsStore.KEY_AUTO_NEXT_REMINDER 同键
internal const val KEY_AUTO_NEXT_REMINDER = "auto_next_reminder"
internal const val KEY_PLAY_FINISH_EXIT_PLAYER = "play_finish_exit_player"
internal const val KEY_VIDEO_CODEC = "video_codec"
// 与 PlayerSettingsStore.KEY_SOFTWARE_VIDEO_DECODER 同键（存储值"开/关"）。
internal const val KEY_SOFTWARE_VIDEO_DECODER = "software_video_decoder"
// 与 PlayerSettingsStore.KEY_SHOW_ONLINE_WATCHING 同键（存储值"开/关"），默认开。
internal const val KEY_SHOW_ONLINE_WATCHING = "show_online_watching"
// 与 PlayerSettingsStore.KEY_SHOW_CHAPTER_BAR 同键（存储值"开/关"），默认关。
internal const val KEY_SHOW_CHAPTER_BAR = "show_chapter_bar"
// 与 PlayerSettingsStore.KEY_SHOW_LIVE_SUPER_CHAT 同键（存储值"开/关"），默认开。
internal const val KEY_SHOW_LIVE_SUPER_CHAT = "show_live_super_chat"
// 与 PlayerSettingsStore.KEY_SHOW_ALWAYS_ON_CLOCK 同键（存储值"开/关"），默认关。
internal const val KEY_SHOW_ALWAYS_ON_CLOCK = "show_always_on_clock"
// 与 PlayerSettingsStore.KEY_BACKGROUND_PLAYBACK 同键（存储值"开/关"），默认关。
internal const val KEY_BACKGROUND_PLAYBACK = "background_playback"
internal const val KEY_SUBTITLE_DEFAULT_MODE = "subtitle_default_mode"
internal const val KEY_SUBTITLE_TEXT_SIZE = "subtitle_text_size"
internal const val KEY_SHOW_VIDEO_DETAIL = "show_video_detail"
internal const val KEY_SHOW_BOTTOM_PROGRESS_BAR = "show_bottom_progress_bar"
internal const val KEY_GIVE_COIN_NUMBER = "give_coin_number"
internal const val KEY_COIN_ALSO_LIKE = "coin_also_like"
internal const val KEY_SHOW_NEXT_PREVIOUS = "show_next_previous"
internal const val KEY_SHOW_DM_SWITCH = "show_dm_switch"
internal const val KEY_SHOW_PLAY_SPEED_BUTTON = "show_play_speed_button"
internal const val KEY_SHOW_PLAYBACK_RATE = "show_playback_rate"
internal const val KEY_MUSIC_ZONE_NORMAL_SPEED = "music_zone_normal_speed"
internal const val KEY_DM_SWITCH = "dm_enable"
internal const val KEY_DM_ALPHA = "dm_alpha"
internal const val KEY_DM_TEXT_SIZE = "dm_text_size"
internal const val KEY_DM_SCREEN_AREA = "dm_area"
internal const val KEY_DM_SPEED = "dm_speed"
internal const val KEY_DM_TRACK_SPACING = "dm_track_spacing"
internal const val KEY_DM_ALLOW_TOP = "dm_allow_top"
internal const val KEY_DM_ALLOW_BOTTOM = "dm_allow_bottom"
internal const val KEY_DM_FILTER_WEIGHT = "dm_filter_weight"
internal const val KEY_DM_ALLOW_VIP_COLORFUL_DM = "dm_allow_vip_colorful_dm"
internal const val KEY_DM_MERGE_DUPLICATE = "dm_merge_duplicate"
internal const val KEY_DM_SMART_SHIELD = "dm_smart_shield"
// 直播抽奖口令屏蔽（issue#122）：只管直播弹幕，键与读取逻辑在 PlayerSettingsStore
internal const val KEY_DM_BLOCK_LOTTERY = PlayerSettingsStore.KEY_BLOCK_LOTTERY_DANMAKU
internal const val KEY_IPV4_ONLY = "ipv4_only"
internal const val KEY_CDN_HEALTH_ROUTING = "cdn_health_routing"
internal const val KEY_DOUYIN_MODE = "douyin_mode"
// 评论面板分屏（issue#150 建议，存储值"开/关"，默认关）：开启后播放页打开评论面板时
// 视频缩小到左侧居中（16:9 小窗+动画），评论从右缘划入；与 CommentSplitscreenStore.STORE_KEY 同键
internal const val KEY_COMMENT_SPLITSCREEN = CommentSplitscreenStore.STORE_KEY
internal const val KEY_RESUME_PLAYBACK = "resume_playback"
internal const val KEY_SPONSOR_BLOCK_ENABLED = "sponsor_block_enabled"
// 空降助手自定义服务器地址（issue#193）：值存 Repository 自有 prefs，不走 appSettings
internal const val KEY_SPONSOR_CUSTOM_SERVER = "sponsor_custom_server"
internal const val KEY_SPONSOR_QR_CONFIG = "sponsor_qr_config"
internal const val KEY_SKIP_OFFICIAL_OP_ED = "skip_official_op_ed"
internal const val KEY_AUDIO_NORMALIZE_LEGACY = "audio_normalize"
internal const val KEY_AUDIO_BALANCE = "audio_balance"

internal const val KEY_SEAMLESS_QUALITY_SWITCH = "seamless_quality_switch"

// —— 动作/信息型伪 key（无落盘值，仅作点击分发与条目刷新寻址）——
internal const val KEY_CLEAR_CACHE = "action_clear_cache"
// 分类页分区显示多选弹窗（issue#117）：勾选落 StringSet（CategoryTabPrefs.KEY），
// 空=默认全部分区显示；条目 info 动态生成「全部/N/总数」
internal const val KEY_CATEGORY_TABS = "action_category_tabs"
internal const val KEY_UI_LANGUAGE = "ui_language"
internal const val KEY_RISK_CONTROL = "action_risk_control"
internal const val KEY_APP_VERSION = "info_app_version"
internal const val KEY_CHECK_UPDATE = "action_check_update"
// 「启动检测更新」开关（issue#133，默认关）：关=启动只捎带红果热更配置，不弹更新提醒。
// MainActivity.checkUpdateOnStartup 按字面量读，两端改 key 必须同步
internal const val KEY_STARTUP_UPDATE_CHECK = "startup_update_check"
// 「更新包保存位置」（issue#129）：内部存储 / U盘。键与读写逻辑在 UpdateStorage，
// 更新确认弹窗内也有同一项的快捷切换，两处同源
internal const val KEY_UPDATE_SAVE_LOCATION = UpdateStorage.KEY_SAVE_LOCATION
internal const val KEY_USAGE_TIPS = "action_usage_tips"
internal const val KEY_X5_CORE = "action_x5_core"
internal const val KEY_LOG_RECORD = "action_log_record"
internal const val KEY_LAN_LOG = "action_lan_log"
internal const val KEY_DEVICE_MODEL = "info_device_model"
internal const val KEY_SYSTEM_VERSION = "info_system_version"
internal const val KEY_SDK_VERSION = "info_sdk_version"
internal const val KEY_CPU_ABI = "info_cpu_abi"
internal const val KEY_SCREEN_RESOLUTION = "info_screen_resolution"
internal const val KEY_WINDOW_METRICS = "info_window_metrics"
internal const val KEY_CODEC = "info_codec"
internal const val KEY_CODEC_INFO = "info_codec_detail"
