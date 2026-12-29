# Q 音助手

用于 Android 版 QQ 音乐的 Xposed 模块。你可以按需精简界面、减少推广，也可以给本地歌曲补齐专辑封面。

[下载最新版](https://github.com/xiangfa-test/QMHelper/releases/latest) · [Xposed 模块仓库](https://github.com/Xposed-Modules-Repo/io.github.xiangfa_test.qmhelper/releases/latest) · [反馈问题](https://github.com/xiangfa-test/QMHelper/issues)

## 安装与设置

1. 安装 APK，在支持 libxposed API 102 或更高版本的 LSPosed 中启用 Q 音助手。
2. 将作用域设为 QQ 音乐（`com.tencent.qqmusic`），重启 QQ 音乐。
3. 打开 **我的 → 更多 → Q 音助手**，首次使用时阅读说明并选择「同意并重启」。

### 小米音乐内置 QQ 音乐服务（实验性基础适配）

小米音乐 4.51.0.1 用户可在 LSPosed 中勾选小米音乐（`com.miui.player`），重启后切换到 QQ 音乐服务。打开 **我的 → 右上角更多 → 通用设置 → Q 音助手**。首次使用需单独确认使用声明，设置与独立版 QQ 音乐分开保存。切回小米音乐服务后，模块停止干预。

目前仅支持部分开屏、首页、我的、收藏、搜索和播放页选项，具体以「功能加载状态」为准。歌单页高刷新率默认关闭，实际刷新率由系统决定，开启后可能增加耗电。设置页已在模拟器验证，小米真机表现仍待确认。

## 主要功能

- **界面精简**　隐藏首页、搜索页和播放器中不常用的入口。
- **推广过滤**　减少开屏广告、推荐流广告和运营弹窗。
- **本地音乐**　修正下载文件名，为未加密的 FLAC、MP3 补齐封面。
- **日常工具**　支持长按复制、自动签到和配置导入导出。

可用选项随 QQ 音乐版本而异，详情见模块设置。

## 使用与反馈

这是非官方项目，与腾讯、QQ 音乐无关。使用模块可能违反服务条款，带来账号受限、闪退等风险。使用前请阅读[免责声明](app/src/main/res/raw/disclaimer_zh_cn.md)。

反馈时请附上 QQ 音乐版本、模块版本和复现步骤。分享截图或诊断日志前，请先遮盖账号、设备信息和访问记录。

## 相关链接

由 [xiangfa-test](https://github.com/xiangfa-test/QMHelper) 继续维护，感谢 [Kofua（zjns）](https://github.com/zjns/QMHelper) 开发原版。

- 软件发布频道 [@QMhelper_new](https://t.me/QMhelper_new)
- 原作者频道 [@bb_show](https://t.me/bb_show)
- 个人频道 [@xiangfa_channel](https://t.me/xiangfa_channel)
- 个人频道 [@onelazyfish](https://t.me/onelazyfish)

## 开源致谢

感谢[引用项目（A–Z）](app/src/main/res/raw/referenced_projects.md)的作者、贡献者和维护者。模块内也可在 **关于 → 引用项目** 中查看同一份清单。

## 许可证

[GNU General Public License v3.0](LICENSE)
