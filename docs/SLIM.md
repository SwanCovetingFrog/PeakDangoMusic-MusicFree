# 精简说明（MusicFree only）

## 保留

- MusicFree 插件：搜索 / 取流 / 歌词 / 推荐榜单
- 播放器：队列、进度、音量、收藏、历史
- 歌词：世界悬浮歌词、屏幕歌词、Folia 样式与全部歌词设置

## 已移除 / 禁用

- 网易云 / QQ / 酷狗 原生扫码登录与曲库
- GD 聚合、哔哩哔哩、YouTube 入口
- 心动模式、原生榜单页（发现页改为 MusicFree 推荐）
- Java 桥非 `musicfree` 请求一律拒绝

## 构建

```powershell
$env:JAVA_HOME = 'D:\Programs\Eclipse Adoptium\jdk-21.0.13.10002-hotspot'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\build.ps1 -GameRoot "你的PEAK目录"
python tools/package.py
```

运行时需要 **Node.js 18+**（MusicFree 插件宿主）。
