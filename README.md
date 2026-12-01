# Q 音助手

适配新版 QQ 音乐 Android 客户端的 Xposed 模块。由 [xiangfa-test](https://github.com/xiangfa-test/QMHelper) 继续维护，感谢 [zjns](https://github.com/zjns/QMHelper) 开发原版。

## 安装

1. 从 [GitHub Releases](https://github.com/xiangfa-test/QMHelper/releases/latest) 或 [Xposed 模块仓库](https://modules.lsposed.org/module/io.github.xiangfa_test.qmhelper) 下载并安装 APK。
2. 在支持 libxposed API 102 的 LSPosed 中启用 Q 音助手，勾选 QQ 音乐（`com.tencent.qqmusic`）作为作用域。
3. 重启 QQ 音乐，从「我的 → 更多 → Q 音助手」打开模块设置。

模块包名为 `io.github.xiangfa_test.qmhelper`。如果手机已装旧包 `me.kofua.qmhelper`，请在 LSPosed 中关闭旧模块并启用新模块，避免两份模块同时注入 QQ 音乐。

本版本以 QQ 音乐 Android 21.0.5.8（7758）为适配目标。宿主升级后，部分功能可能需要重新适配。

## 功能

- 首页顶部标签、搜索、播放页、评论区和「我的」页净化
- 按项隐藏「更多」页条目及顶部快捷入口
- 强制关闭「锁屏图片设置 → 使用QQ音乐锁屏」，QQ音乐不再接管锁屏图片
- 解密已下载音乐，并给明文音乐（FLAC / MP3）自动写入专辑封面
- 普通每日签到和会员星动福利站自动签到

## 代办
- ~~搜索屏蔽待修复~~（已有「净化搜索」，可选广告/推荐列表/滚动热词）
- 首页听书与AI作歌待屏蔽
- 首页右上角赚金币控件待屏蔽
- ~~搜索页元宝待屏蔽~~（净化搜索的「广告」项已覆盖该位置）
- ~~金币自动签到待制作~~（已有「自动签到」与「会员星动福利站自动签到」）
- ~~非会员时弹出的的会员广告屏蔽~~（「屏蔽所有三方推广」+「隐藏会员购买横条」）
- ~~适配正式版~~（当前按 21.0.5.8 / 7758 适配）
- ~~我的页控件隐藏~~（隐藏音乐空间入口 / 隐藏我的页下拉入口 / 移除创作中心 / 下移最近播放）
- 屏蔽播放页的领养音乐盆栽动画
- ~~再次尝试修复被恢复的锁屏图片~~（「强制关闭锁屏图片」已接管读写并复位）
#备忘录
## Telegram 频道

- 原作者频道 [@bb_show](https://t.me/bb_show)
- 维护者频道 [Q音助手 New](https://t.me/QMhelper_new)

## 许可证

[GNU General Public License v3.0](LICENSE)
