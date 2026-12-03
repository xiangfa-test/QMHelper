# Q 音助手

适配 QQ 音乐 Android 的 Xposed 模块。由 [xiangfa-test](https://github.com/xiangfa-test/QMHelper) 继续维护，感谢 [Kofua（zjns）](https://github.com/zjns/QMHelper) 开发原版。

## 安装

1. 下载并安装最新版 APK。[源码仓库下载](https://github.com/xiangfa-test/QMHelper/releases/latest) · [Xposed 模块仓库下载](https://github.com/Xposed-Modules-Repo/io.github.xiangfa_test.qmhelper/releases/latest)
2. 在支持 libxposed API 102 的 LSPosed 中启用 Q 音助手，作用域选择 QQ 音乐（`com.tencent.qqmusic`）。
3. 重启 QQ 音乐，从「我的 → 更多 → Q 音助手」打开模块设置。

当前适配目标为 QQ 音乐 Android 21.0.5.8（7758）。模块包名为 `io.github.xiangfa_test.qmhelper`。如果装过 `me.kofua.qmhelper`，请先在 LSPosed 中关闭旧模块。

正式版 1.4.2 修复了开启「隐藏开屏推广」后的启动等待问题。首页「AI 作歌」隐藏与「听书／有声」标签过滤修复已进入源码，随下一次正式发布提供。

## CI 测试包

提交推送到 `master` 后，GitHub Actions 会运行单元测试和 Android Lint，并构建 APK。打开一次成功的主分支构建，在 **Artifacts** 下载 `QMHelper-CI-r…` 压缩包，解压后安装 APK。构建产物保留 14 天。[GitHub Actions](https://github.com/xiangfa-test/QMHelper/actions/workflows/android.yml)

主分支测试包名为 `io.github.xiangfa_test.qmhelper.ci`，可以和正式版并存，也可以覆盖安装此前同签名的主分支测试包。在 LSPosed 为 QQ 音乐启用测试包前，请先关闭正式版的作用域。拉取请求的预览包使用单独的包名和临时签名，切换到另一次预览构建时可能需要先卸载旧预览包。

## 功能概览

| 范围 | 功能 |
| --- | --- |
| 首页 | 隐藏顶部标签、直播推荐、运势牌、赚钱入口及会员推广。 |
| 我的与更多 | 隐藏签到日历、换肤和下拉活动入口，精简个人卡片及头像下方推广，按项隐藏「更多」页条目。 |
| 搜索与评论 | 隐藏滚动热词、推荐热词、快捷入口、元宝及推广，隐藏评论横幅和评论列表推荐。 |
| 播放与广告 | 隐藏直播引导、当前收听、分享引导、音乐宠物、赚钱和换肤入口，关闭上滑看视频、律动光效和 QQ 音乐锁屏。可隐藏开屏推广、第三方推广及部分广告页面。 |
| 便捷功能 | 长按自由复制，金币中心与会员星动福利站自动签到。 |
| 下载与本地音乐 | 修正下载文件名，解密已下载的音乐，自动或手动补齐未加密 FLAC、MP3 的专辑封面。扫描时跳过已有封面的文件。 |
| 实验性功能 | 入口在 Q 音助手设置页顶部。可禁止首页自动刷新、减少视频组件预加载、减少网页预建和减少后续歌曲预取。后三项在完全退出并重新打开 QQ 音乐后生效。当前适配 QQ 音乐 21.0.5.8，功能可能无法按预期工作。 |
| 设置与诊断 | 导入和导出配置，查看功能加载状态，记录和分享广告接口日志。 |

## 待办

- [ ] 在有声书自动购买提醒再次投放时，复核弹窗拦截效果。
- [ ] 补测 3D 播放样式中的音乐宠物场景。

## 反馈

报告问题时请附上 QQ 音乐版本、模块版本及触发场景。推广问题可附截图和相关广告接口日志。[GitHub Issues](https://github.com/xiangfa-test/QMHelper/issues)

## Telegram 频道

- 软件发布频道 [@QMhelper_new](https://t.me/QMhelper_new)
- 原作者频道 [@bb_show](https://t.me/bb_show)
- 个人频道 [@xiangfa_channel](https://t.me/xiangfa_channel)
- 个人频道 [@onelazyfish](https://t.me/onelazyfish)

## 许可证

[GNU General Public License v3.0](LICENSE)
