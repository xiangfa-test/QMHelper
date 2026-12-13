# Q 音助手

适配 QQ 音乐 Android 的 Xposed 模块。由 [xiangfa-test](https://github.com/xiangfa-test/QMHelper) 继续维护，感谢 [Kofua（zjns）](https://github.com/zjns/QMHelper) 开发原版。

> **免责声明**：本模块为非官方开源项目，与腾讯、QQ 音乐无关。使用本模块可能违反 QQ 音乐的服务条款，存在账号受限、闪退、功能异常等风险，一切后果由使用者自行承担，作者和维护者不提供担保，也不承担责任。完整内容见 [免责声明](app/src/main/res/raw/disclaimer_zh_cn.md)。

## 安装

1. 下载并安装最新版 APK。[源码仓库下载](https://github.com/xiangfa-test/QMHelper/releases/latest) · [Xposed 模块仓库下载](https://github.com/Xposed-Modules-Repo/io.github.xiangfa_test.qmhelper/releases/latest)
2. 在支持 libxposed API 102 或更高版本的 LSPosed 中启用 Q 音助手，作用域为 QQ 音乐（`com.tencent.qqmusic`）。
3. 重启 QQ 音乐。首次使用时，从「我的 → 更多 → Q 音助手」阅读使用说明并选择「同意并重启」。已有模块设置或缓存的用户升级后可继续使用。

正式版 1.5.0 在 QQ 音乐 Android 21.0.6.3 Beta（7803）上测试。模块包名为 `io.github.xiangfa_test.qmhelper`。升级旧包 `me.kofua.qmhelper` 时，请先关闭旧模块。

[1.5.1 预览版](https://github.com/xiangfa-test/QMHelper/releases/tag/v1.5.1-preview) 使用正式包名和签名，可覆盖安装 1.5.0。新增播放页菜单逐项隐藏、搜索框提示文字清空和桌面小组件推荐弹窗过滤；「屏蔽第三方推广」参考 [Hookit](https://github.com/DreamFlyi/Hookit) 补充了 8 处广告入口。完整改动见[更新日志](docs/RELEASE-1.5.1-preview.zh-CN.md)。

## CI 测试包

在 [GitHub Actions](https://github.com/xiangfa-test/QMHelper/actions/workflows/android.yml) 的 **Artifacts** 下载测试包（保留 14 天），解压后安装 APK。LSPosed 中只启用一个版本。

## 功能概览

| 范围 | 功能 |
| --- | --- |
| 首页 | 隐藏顶部标签、直播推荐、运势牌、赚钱入口、会员推广及金币签到弹窗。 |
| 我的与更多 | 隐藏签到日历、换肤和下拉活动入口，精简个人卡片及头像下方推广，按项隐藏「更多」页条目。 |
| 搜索与评论 | 隐藏滚动热词、推荐热词、快捷入口、元宝及推广，隐藏评论区广告、横幅和列表推荐。 |
| 播放与广告 | 隐藏直播引导、当前收听、分享引导、音乐宠物、赚钱和换肤入口，关闭上滑看视频、律动光效和 QQ 音乐锁屏。可隐藏开屏推广、第三方推广、一天绿钻体验卡弹窗及部分广告页面。 |
| 便捷功能 | 长按自由复制，金币中心与会员星动福利站自动签到。 |
| 下载与本地音乐 | 修正下载文件名，自动或手动补齐未加密 FLAC、MP3 的专辑封面。扫描时跳过已有封面的文件。 |
| 实验性功能 | 底部导航和迷你播放栏液态玻璃（Android 12 及以上）、拦截部分推广通知、禁止首页自动刷新，以及减少视频、网页和歌曲预加载。 |
| 设置与诊断 | 导入和导出配置，查看功能加载状态，记录和分享广告接口日志及网页诊断日志。 |

以及不可视内容

## 待办

- [ ] 待添加「自动领取会员成长值」

## 反馈

报告问题时请附上 QQ 音乐版本、模块版本及触发场景。推广问题可附截图和相关广告接口日志。[GitHub Issues](https://github.com/xiangfa-test/QMHelper/issues)

## Telegram 频道

- 软件发布频道 [@QMhelper_new](https://t.me/QMhelper_new)
- 原作者频道 [@bb_show](https://t.me/bb_show)
- 个人频道 [@xiangfa_channel](https://t.me/xiangfa_channel)
- 个人频道 [@onelazyfish](https://t.me/onelazyfish)

## 许可证

[GNU General Public License v3.0](LICENSE)
