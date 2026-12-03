# 在你上传的 PeakDangoMusic 2.4.7 源码中启用 MusicFree

## 相对你截图里的问题

1. **界面仍是 LX** → 你装的是官方 2.4.7，不是本源码编译结果。必须重新 `build.ps1`。
2. **`InvalidPathException`** → 旧代码只认本地文件路径；你填了 gitcode 的 **URL**。  
   本版 `MusicFreeAdapter` **同时支持本地 `.js` 和 http(s) URL**（URL 会先下载到临时目录再加载）。

## 已改文件（相对 2.4.7 原包）

| 文件 | 改动 |
|------|------|
| `source/MuoniumBridge/platforms/MusicFreeRuntime.java` | **新增** Rhino 插件宿主 |
| `source/MuoniumBridge/src/MusicFreeAdapter.java` | **新增** search / resolve / 歌词；支持 URL |
| `source/MuoniumBridge/src/PeakMuoniumBridge.java` | `musicfree` → MusicFreeAdapter |
| `source/.../MuoniumHub.cs` | 标签 MusicFree、Source=`musicfree`、首页 UI |
| `source/.../MuoniumClient.cs` | 传 scriptPath |
| `source/.../MusicSettings.cs` | 配置说明 |
| `source/.../Plugin.cs` | 改路径时刷新缓存 |

旧 `LxAdapter` 仍在，但 UI 不再走它。

## 构建（必须两步都做）

需要：**.NET SDK**、**JDK 21+**（`JAVA_HOME` 或 PATH 里有 javac）、**Node 24+**、**Python 3**

在本目录（`PeakDangoMusic-247`）执行：

```powershell
# 1) 完整构建：C# 插件 + Muonium Java 桥 + Folia
.\build.ps1 -GameRoot "你的PEAK安装目录"
# 例如: .\build.ps1 -GameRoot "D:\SteamLibrary\steamapps\common\PEAK"

# 2) 打安装包
python tools/package.py
```

若 `build.ps1` 里 Java 失败，可单独先编桥：

```powershell
python source/MuoniumBridge/build.py --jdk "C:\Path\To\JDK-21"
```

产物大致在 `artifacts/`（以 `tools/package.py` 输出为准）。

## 安装到游戏

1. **完全退出 PEAK**
2. 用 `一键安装.cmd`，或手动：
   - `PeakDangoMusic.dll` → `BepInEx/plugins/`
   - 整个 `PeakDangoMusic` 文件夹（含 `Muonium/PeakMuoniumBridge.jar`）→ `BepInEx/plugins/PeakDangoMusic/`
3. **不要只替换 DLL**——Java 桥没换的话 MusicFree 不会生效。

## 游戏内使用

1. 主菜单 → 音乐播放器 → 顶栏 **MusicFree**
2. 首页「插件路径 / URL」填你自己的 MusicFree 插件：
   - 本地 `.js` 文件路径，或
   - http(s) 直链（`.js` 或 `plugins.json` 订阅）
3. 点 **加载并检查插件**（应显示「已就绪：\<platform\>」）
4. 搜索 → 点歌播放

> 请自行准备合法可用的 MusicFree 插件；本仓库不附带第三方插件地址或文件。

## 配置文件

`BepInEx/config/local.peak.dangomusic.cfg` 中键名仍是旧的（兼容）：

```
连接\MusicFree插件路径 = https://...
```

（若已有 `LX脚本路径`，会显示为 MusicFree 插件路径；也可直接改文件。）

## 仍可能失败的情况

| 现象 | 原因 |
|------|------|
| 界面仍是 LX | 没用新编的 DLL / 没装完整包 |
| 加载插件报语法/转译 | Closure 转译组件未下载完（进一次 LX/MusicFree 页会触发） |
| 能搜不能播 | 插件 `getMediaSource` 第三方接口挂了；看 `BepInEx/LogOutput.log` |
| 格式 flac/m4a | Unity 不支持，需插件返回 mp3 |

日志：`BepInEx/LogOutput.log`
