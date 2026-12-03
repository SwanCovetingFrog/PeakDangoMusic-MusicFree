# 精简架构：MusicFree 听歌 + Dango 歌词

## 目标

- **听歌**：只用 MusicFree 插件（搜索 / 取流 / 插件歌词）
- **显示**：保留 Dango 世界歌词、屏幕歌词、Folia 样式及全部歌词设置

## 数据流

```text
MusicFree 插件 (.js)
    → MuoniumBridge MusicFreeAdapter (search / resolve / getLyric)
    → AggregatePlayer 播放 + LyricsTimeline
    → MusicClient.Snapshot
    → WorldLyrics / ScreenLyrics / FoliaView（悬浮歌词设置仍有效）
```

## UI 精简

| 位置 | 变化 |
|------|------|
| 顶栏音源 | 只保留 **MusicFree**（默认 platform=6） |
| 侧栏品牌 | MUSICFREE · Dango 歌词 · 插件听歌 |
| 窗口标题 | MusicFree · Dango 歌词播放器 |
| 悬浮歌词设置 | 保留；连接页改为说明「歌词来自游戏内播放」 |
| 原生扫码/多平台 | 顶栏已隐藏；账号页仅作说明 |

## 构建

```powershell
cd PeakDangoMusic-247
$env:JAVA_HOME = 'D:\Programs\Eclipse Adoptium\jdk-21.0.13.10002-hotspot'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\build.ps1 -GameRoot "你的PEAK目录"
python tools/package.py
```

完整安装后：播放器 → MusicFree → 插件 URL → 加载 → 搜索播放 → 地图/悬浮歌词自动跟随。

## 仍保留的原生代码

`LxAdapter`、Muonium 原生网易云/QQ 等 Java 代码仍在 jar 里，但 **UI 默认不再进入**；需要时可改回顶栏多音源。
