# 宿主 APK 归档（不进 git）

这个目录存从模拟器/真机拉下来的 QQ 音乐安装包，供 DexSQL / jadx 做适配核对。
`*.apk` 已被 `.gitignore` 忽略，不会进仓库。

| 文件 | 版本 | versionCode | 大小 | SHA-256 |
| --- | --- | --- | --- | --- |
| `qqmusic-21.0.5.8.apk` | 21.0.5.8 | 7758 | 205,459,100 | `a3330a46c8f4b83abb5bcc2c2c87f8de5e9693c37b2d7475429d5ab5268eef18` |
| `qqmusic-21.0.5.5.apk` | 21.0.5.5 | 7755 | 205,414,855 | 见历史提交 |

## 重新拉取（宿主更新后）

```powershell
adb -s 127.0.0.1:7555 shell "dumpsys package com.tencent.qqmusic | grep -E 'versionCode|versionName'"
$path = (adb -s 127.0.0.1:7555 shell "pm path com.tencent.qqmusic").Trim().Replace("package:", "")
adb -s 127.0.0.1:7555 pull $path "C:\Users\xiang\Documents\deepseek-harness\default-workspace\QMHelper\_host\qqmusic-<版本>.apk"
Get-FileHash "_host\qqmusic-<版本>.apk" -Algorithm SHA256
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
jadx --single-class com.tencent.qqmusiccommon.storage.k --single-class-output k.java _host\qqmusic-21.0.5.8.apk
```