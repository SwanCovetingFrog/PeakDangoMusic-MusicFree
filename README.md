# PeakDangoMusic · MusicFree + Dango 歌词（PEAK）

在 PEAK 里用 **[MusicFree](https://github.com/maotoumao/MusicFree) 插件**搜索、播放，地图/屏幕歌词继续用 **Dango / Folia** 渲染与全部歌词设置。

本仓库基于 [ZHIZHU4410/PeakDangoMusic](https://github.com/ZHIZHU4410/PeakDangoMusic) 精简改造：**去掉网易云 / QQ / 酷狗 / GD 等原生多平台登录与曲库**，听歌只走 MusicFree 插件。

- 上游作者：**布洛芬（ZHIZHU4410 / BLF4410）** · [爱发电](https://afdian.com/a/blf4410)  
- 本仓库：https://github.com/SwanCovetingFrog/PeakDangoMusic-MusicFree  
- 插件协议与 MusicFree 桌面版兼容；**本仓库不附带任何第三方插件地址或文件**

[安装说明](packaging/安装说明.md) · [源码许可](SOURCE.md) · [MusicFree 说明](docs/MUSICFREE-README.md) · [精简说明](docs/SLIM.md)

## 功能

### 听歌（MusicFree 插件）

- 顶栏仅 **MusicFree** 音源；首页填写插件 **本地 `.js` 路径** 或 **http(s) URL**（含 `plugins.json` 订阅）
- 搜索、播放、发现歌单/榜单、本地收藏、播放历史、播放队列
- 插件提供 `search` / `getMediaSource` / `getLyric` 等能力；推荐/榜单依赖插件是否实现对应方法
- 运行时需要 **Node.js 18+**（PATH 中有 `node`），插件在独立 Node 进程中执行

### 歌词（Dango / Folia）

- 世界悬浮歌词、屏幕歌词、Folia 全部样式、本地字体、昼夜字色、光晕、翻译、天气效果
- 设置页可调位置、动画、偏移、字号等；歌词设置独立于播放器窗口
- 地图可选闲置运镜、热门评论等原有体验（部分依赖历史功能，以实机为准）

### 其它

- 右 Shift 打开/收起播放器；关闭后可显示顶部小窗
- 收藏 / 历史 / 队列保存在本机 `BepInEx/config/PeakDangoMusic-Library.json`
- 音频由游戏内播放器解码；部分格式可能需要插件返回 **MP3/OGG**

## 安装

需要 **Windows x64**、**PEAK Mono**、**BepInEx 5**、**Node.js 18+**。

1. 退出 PEAK  
2. 解压完整包，运行 **一键安装.cmd**，或手动复制：
   - `PeakDangoMusic.dll` → `BepInEx/plugins/`
   - 整个 `PeakDangoMusic` 文件夹（含 `Muonium`、`Folia`、`MusicFreeHost`）→ `BepInEx/plugins/PeakDangoMusic/`
3. 确认系统已安装 Node（`node -v`）  
4. 启动游戏 → 主菜单 **音乐播放器** → 顶栏 **MusicFree** → 填插件路径/URL → **加载并检查插件** → 搜索播放

Thunderstore Mod Manager：把 DLL 与 `PeakDangoMusic` 文件夹放进当前 Profile 的 `BepInEx/plugins`，再 Start modded；不要只复制 DLL。

日志：`BepInEx/LogOutput.log`  
配置：`BepInEx/config/local.peak.dangomusic.cfg`

## 构建

需要：**.NET SDK**、**JDK 21+**、**Node.js 24+**（含 npm）、**Python 3**。

```powershell
# 可选：指定 JDK
$env:JAVA_HOME = 'D:\Path\To\jdk-21'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

.\build.ps1 -GameRoot "你的PEAK安装目录"
python tools/package.py
```

`GameRoot` 必须同时包含 `PEAK_Data` 与已安装的 `BepInEx`。

Java 桥可单独构建：

```powershell
python source/MuoniumBridge/build.py --jdk "D:\Path\To\jdk-21"
```

## 使用 MusicFree 插件

1. 准备你自己的 MusicFree 插件（本地 `.js` 或可访问的 URL）  
2. 游戏内 **MusicFree** 页粘贴路径/URL  
3. **加载并检查插件**，状态应显示「已就绪：\<platform\>」  
4. 搜索 → 点歌播放；歌词随进度显示  

请自行准备合法可用的插件；版权与接口可用性由插件作者与上游决定。

## 架构（简图）

```text
MusicFree 插件 (.js)
    → Node host（MusicFreeHost/host.js）
    → MuoniumBridge MusicFreeAdapter
    → AggregatePlayer 播放 + 歌词时间轴
    → WorldLyrics / ScreenLyrics / FoliaView
```

原生网易云/QQ 等 Java 代码可能仍在源码树中，但 **本版 UI 与桥接默认只服务 MusicFree**。

## 许可

- Dango / 插件相关：**GPL-3.0**（见 [LICENSE](LICENSE)）  
- Folia 及渲染适配：**AGPL-3.0**（见 [FOLIA-LICENSE.txt](FOLIA-LICENSE.txt)）  
- Muonium 原生服务参考：**Apache-2.0**（见 [NOTICE.md](NOTICE.md)、[docs/MUONIUM.md](docs/MUONIUM.md)）  
- MusicFree：AGPL-3.0（本仓库仅做宿主集成，不打包其应用）  
- 详细上游与改动：[SOURCE.md](SOURCE.md)

二次分发请保留上述许可证与出处。请勿提交账号凭证、个人曲库或已下载音频。

## 验证与限制

- 插件能否搜到歌、能否播，取决于插件实现与上游接口  
- 部分音频为 m4a/flac 时，Unity 可能无法直接播放，需插件返回 mp3 或自行转码  
- 扫码/云端账号功能已从本精简版移除；收藏与队列仅本机  
- 日志与诊断：`BepInEx/LogOutput.log`；请勿分享凭证文件  

上游验证记录见 [VERIFICATION.zh-CN.md](VERIFICATION.zh-CN.md)（原项目文档，部分内容对应多平台时代）。
