<p align="center">
  <img src="app/src/main/res/mipmap-nodpi/ic_launcher.png" width="96" height="96" alt="Btv 应用图标">
</p>

<h1 align="center">MyTVB</h1>

<p align="center">面向 Android TV 的第三方哔哩哔哩客户端，支持遥控器和触屏，也适配平板与车机。</p>

<p align="center">
  <a href="https://github.com/youngnet/MyTVB/releases/download/v2.1.43/MyTVB-v2.1.43-release.apk"><strong>下载 v2.1.43 APK</strong></a>
  · <a href="https://github.com/youngnet/MyTVB/releases/latest">最新发布</a>
  · <a href="CHANGELOG.md">更新日志</a>
  · <a href="#遥控器速查">遥控器速查</a>
  · <a href="#少儿模式与家庭-pin">家长指南</a>
</p>

## 安装与更新

**v2.1.43** 于 2026 年 12 月 28 日发布，支持 Android 6.0 及以上的 32 位和 64 位 ARM 设备。安装后，请在应用列表里找 **Btv**。

- **首次安装**　下载上方 APK，用 U 盘或局域网传到电视，再用电视的文件管理器打开安装。只需安装 APK，发布页的 [SHA-256 校验文件](https://github.com/youngnet/MyTVB/releases/download/v2.1.43/MyTVB-v2.1.43-release.apk.sha256) 和 `version.json` 无需安装。
- **更新应用**　打开「设置 → 关于 → 检查更新」，也可以开启「启动检测更新」。新版会在安装更新前检查文件完整性和签名。若提示签名不匹配，请先核对旧版来源，直接卸载会清除本地数据。

## 电视端常用功能

| 想做什么 | 从哪里开始 |
| --- | --- |
| 浏览首页 | 从顶部导航切换频道，在首页大图查看推荐，或从「继续观看」接着看。返回列表时会优先选中上次的视频。 |
| 整理首页 | 在「设置 → 显示 → 首页页签」选择要显示的栏目。短按确定切换显隐，长按后用上下键排序，触屏可长按拖动。 |
| 看视频、番剧和影视 | 支持选集、字幕、倍速、评论和楼中楼回复。可调整弹幕字号、透明度、速度与显示区域，也可开启智能防挡。 |
| 看直播、听广播 | 在「设置 → 电视广播」按需开启 B 站直播、电视直播或广播入口。长按电台可收藏或取消收藏。这里也能开启影视和红果短剧入口。 |
| 从手机投屏 | 在「设置 → 通用」开启「手机投屏」。手机和电视连入同一局域网后，从手机哔哩哔哩客户端选择对应的「我的小电视」设备。 |

支持扫码登录和简体中文、繁體中文、English 三种界面语言。4K、8K、HDR 和杜比视界的可用性取决于片源、账号权限和设备解码能力。

## 遥控器速查

| 场景 | 操作 |
| --- | --- |
| 首页大图 | 焦点在大图按钮上时，按 ↑ 回到顶部导航，按 ↓ 进入下方卡片。 |
| 视频卡片 | 长按确定打开快捷菜单，可选择稍后观看、收藏、查看详情等。可用选项随页面而异。 |
| 普通视频播放中 | 长按确定临时加速，松手恢复原速。控制栏收起时，轻按 ← 或 → 每次跳转 10 秒，可连续按，长按可快速定位。 |
| 电视直播 | 控制栏收起时，按 ↑ 或 ↓ 切台，按确定显示控制栏，按 ← 或菜单键打开频道列表。 |

「设置 → 常用」可快速调整默认首页、画质、字幕、弹幕、进度恢复和后台播放。要更换遥控器按键，进入「通用 → 自定义播放快捷键」。要调整按钮顺序，进入「播放界面 → 控制栏按钮排序」。

### 睡眠定时

普通视频播放时按菜单键，选择「睡眠定时」。广播播放后，可在广播页选择同名按钮。两者都支持 **15、30、45、60、90、120 分钟**，到时暂停播放。重新打开定时菜单可查看剩余时间或取消定时。

- 视频还可选择「播完本集停止」。手动切换视频后，本集定时会取消。
- 广播切台会保留倒计时。离开广播页或切到后台会停止播放并取消定时。

## 少儿模式与家庭 PIN

在电视上打开 **设置 → 青少年 → 少儿模式**。建议先设置家庭 PIN 和每日限额，再选择「进入少儿推荐」。家长可以管理推荐分类和本机片单。调整本机片单不会改动云端内容。

### 第一次设置

1. 选择「家庭 PIN」，通过家长验证后，用遥控器数字键或屏幕键盘连续两次输入相同的 **4 位数字**。
2. 记下只显示一次的 **8 位恢复码**，再选择「已记好，保存」。更改或重设 PIN 后，请保存新恢复码，旧码会失效。
3. 在「每日限额」选择每天可用的分钟数，再从「计时模式」中选择如何计时。选择「进入少儿推荐」并确认。

启用家庭 PIN 后，退出少儿模式、解锁今天、管理分类和片单、修改保护设置都需要 PIN。在少儿模式下直接关闭应用，重新打开后仍会进入少儿模式。

<details>
<summary>尚未设置家庭 PIN，如何通过首次验证？</summary>

在家长验证框内，用遥控器依次按 ↑ ↑ ↓ ↓ ← → ← →，或在触屏上快速连点验证区域 7 次。设置家庭 PIN 后，这两种方式不再生效。

</details>

忘记 PIN 时，选择「忘记 PIN」并输入恢复码。重设后需用新 PIN 重新验证原操作。PIN 和恢复码合计连续输错 5 次，需要等待 60 秒再试。家庭 PIN 仅在本机生效，请妥善保管恢复码。

### 每日限额怎么计算

| 计时模式 | 计入每日限额的时间 |
| --- | --- |
| 未播放时间不计时 | 只计正片和静音预览的播放时间，浏览、暂停和切到后台时不计时。 |
| 全计时 | 在少儿模式中，播放、浏览、暂停和后台时间都计入。退出少儿模式、关闭应用或关机后停止计时。 |

达到限额后，家长可选择「家长解锁今天」。调整限额会保留当天已用时长。同一天重启也会保留已用时长和解锁状态。每天本地时间零点重新计时，前一天的解锁随之失效。把日期调回过去再调回来，也不会重复获得额度。

如需定时休息，在「设置 → 青少年 → 时间限制」同时设置「观看时长上限」和「休息时长」。例如，每天限看 60 分钟，每看 20 分钟休息 10 分钟。第一次休息结束后，连续观看时间重新计算，当天还剩 40 分钟可看（按播放时间计时）。

## 界面截图

<details>
<summary>早期版本截图（当前电视首页已改用顶部导航）</summary>

**首页**

![早期版本首页](https://github.com/user-attachments/assets/b746a1dd-8243-4378-a1ea-c023460323b7)

**播放与弹幕**

![早期版本播放与弹幕](https://github.com/user-attachments/assets/4a0199e0-64a0-4762-9d45-8ec2ff58524a)

**屏蔽设置**

![早期版本屏蔽设置](https://github.com/user-attachments/assets/cae6be14-85cb-41e0-bfee-098214ffbb43)

</details>

## 本地构建

项目使用 Kotlin 2.1.0、AndroidX、Koin、Coroutines、Flow、Retrofit、OkHttp 和 DataStore。视频播放基于 Media3 / ExoPlayer，电视直播默认使用原生极速模式，也支持 WebView 播放。

使用 JDK 17、Android SDK 35、NDK 25.1.8937393 和 CMake 3.22.1。在仓库根目录用 Bash 或 Git Bash 运行以下命令。

```bash
# 构建可与正式版共存的测试包
bash gradlew :app:assembleDebug -PapplicationId=com.mytvb.dev

# 运行单元测试和 Android 静态检查
bash gradlew :app:testDebugUnitTest :app:lintDebug
```

测试包位于 `app/build/outputs/apk/debug/app-debug.apk`。正式包的应用 ID 为 `com.mytvb`，版本码为 `137`。签名和发布验证见[发布说明](docs/optimization-checks.md#后续发布)。

## 致谢

- [bilibili-API-collect](https://github.com/SocialSisterYi/bilibili-API-collect) 整理了 B 站 API。
- [BBLL](https://github.com/xiaye13579/BBLL) 为大部分页面和操作逻辑提供了参考。
- [PiliPlus](https://github.com/bggRGjQaUbCoE/PiliPlus)、[BiliPai](https://github.com/jay3-yy/BiliPai) 和 [Blbl](https://github.com/cat3399/blbl) 为部分功能提供了参考。
- [NativeWasmTv](https://github.com/buhanzhe/NativeWasmTv) 和 [TvWasm/cjs](https://github.com/TvWasm/cjs) 为 CCTV 直播原生播放和 H5e 封装提供了参考。
- [cctv-h5e-decrypt](https://github.com/xiaoxi-ij478/cctv-h5e-decrypt)（MIT）提供了 CCTV H5e 的 Wasm 转译产物。
- 感谢其他开源第三方 B 站客户端。项目使用 [Codex](https://openai.com/) 和 [智谱 AI](https://bigmodel.cn/) 辅助开发。

## 使用说明与免责声明

- 本项目仅供学习交流与技术研究，不得用于非法活动、干扰 B 站正常运营或牟利。项目本身无盈利，第三方盈利行为与本项目无关。
- 请勿在 B 站、官方账号区域（含微博评论区）及微信公众号宣传本项目。
- 视频、弹幕、图片和文字等内容的权利归 Bilibili 及相应权利人所有。「Bilibili」「B 站」及相关标识的商标权归上海宽娱数码科技有限公司所有。本项目与哔哩哔哩官方无关联。
- 登录凭据保存在本机。登录、播放和检查更新等功能会访问相应的网络服务。请只在可信网络中使用投屏和扫码配置。
- 本项目按现状提供，不保证功能持续可用或稳定。因使用本项目产生的直接或间接损失，作者不承担责任。如有侵权，请联系作者核实处理或下架。
