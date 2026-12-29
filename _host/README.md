# 宿主 APK 归档

宿主 APK 存放在忽略提交的 `dist/_host/`，用于本地适配核对。

| 文件 | 版本 | versionCode | 大小（字节） | SHA-256 |
| --- | --- | --- | --- | --- |
| `miui-player-4.51.0.1-4510001.apk` | 小米音乐 4.51.0.1 | 4510001 | 174,552,543 | `9a370ffd27a0a0d156621a978dcba9f54a3cd5ac3674b39a88055bed27621188` |
| `qqmusic-21.0.7.8-7858.apk` | 21.0.7.8 | 7858 | 223,695,286 | `ec81ae35a437ab2099bb9f4c2ad0665806b0fbeb165884d152ca291cd239c685` |
| `qqmusic-21.0.7.5-7855.apk` | 21.0.7.5 | 7855 | 223,637,741 | `65a281951c066a0aa534279f4903672af5fb6bcf4f1b705cf01a3331fb7d0fad` |
| `qqmusic-21.0.7.3-7853.apk` | 21.0.7.3 | 7853 | 223,571,265 | `5d871b0b8ebbc76b0f2bccd462fedf05ea93c4cc488b19bb548f72c3416ff6f1` |
| `qqmusic-21.0.6.3-7803.apk` | 21.0.6.3 Beta | 7803 | 205,271,822 | `b654c75b782ad4180ded701e8af7be61b28a4c2136254787c00de7bdd9b60d1a` |
| `qqmusic-21.0.5.8.apk` | 21.0.5.8 | 7758 | 205,459,100 | `a3330a46c8f4b83abb5bcc2c2c87f8de5e9693c37b2d7475429d5ab5268eef18` |
| `qqmusic-21.0.5.5.apk` | 21.0.5.5 | 7755 | 205,414,855 | 见历史提交 |

## 拉取宿主 APK

在仓库根目录运行 `adb devices -l`，用实际串口替换下列 `<设备串口>`。如果 `pm path` 返回多个路径，按原文件名保存 `base.apk` 和所有 split APK。

```powershell
$device = '<设备串口>'
adb -s $device shell dumpsys package com.tencent.qqmusic | Select-String 'versionCode=|versionName='
$apks = adb -s $device shell pm path com.tencent.qqmusic
$folder = 'dist/_host/qqmusic-<版本>'
New-Item -ItemType Directory -Force $folder | Out-Null
foreach ($line in $apks) {
    if ($line -match '^package:(.+)$') {
        adb -s $device pull $Matches[1].Trim() $folder
    }
}
Get-ChildItem $folder -Filter '*.apk' | Get-FileHash -Algorithm SHA256
```

## 常见核对入口

DexSQL（常开 MCP 或 CLI `dexsql.exe query -i <apk> --sql "..."`）：

```sql
-- 锚点字符串是否还在
SELECT method_class, method_name, substr(value,1,60) FROM method_strings
WHERE value LIKE '%getDownloadSongName%' LIMIT 5;

-- 关键类/方法是否存在
SELECT class_descriptor, name, descriptor FROM methods
WHERE class_descriptor='Lcom/tencent/qqmusicplayerprocess/audio/playermanager/EKeyDecryptor;';
```

jadx（单类精读）：

```powershell
jadx --single-class com.tencent.qqmusiccommon.storage.k --single-class-output k.java dist\_host\qqmusic-21.0.5.8.apk
```