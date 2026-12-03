# MusicFree 插件接入说明

本精简版在 PeakDangoMusic 2.4.7 基础上，将音源改为 **MusicFree 插件协议**（与 [MusicFree](https://github.com/maotoumao/MusicFree) 桌面版兼容）。

## 与原版差异

| 项 | 说明 |
|----|------|
| 音源 | 仅 **MusicFree**（网易云/QQ/酷狗/GD 等原生入口已隐藏） |
| 插件路径 | 支持本地 `.js`、http(s) URL、`plugins.json` 订阅 |
| 运行时 | 需要本机 **Node.js 18+**，插件在 Node 进程中执行 |
| 歌词 | 仍用 Dango / Folia 渲染与设置 |

## 主要改动文件

| 文件 | 说明 |
|------|------|
| `source/MuoniumBridge/resources/muonium/MusicFreeHost/host.js` | Node 插件宿主（sandbox / axios 垫片） |
| `source/MuoniumBridge/platforms/MusicFreeNodeHost.java` | C# ↔ Node 通信 |
| `source/MuoniumBridge/src/MusicFreeAdapter.java` | search / resolve / 歌词 / 推荐 |
| `source/PeakDangoMusic/.../MuoniumHub.cs` | 界面与 `musicfree` 路由 |
| `source/PeakDangoMusic/.../MuoniumClient.cs` | 传入插件路径 |

## 构建

```powershell
$env:JAVA_HOME = 'D:\Path\To\jdk-21'   # 按本机 JDK 修改
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\build.ps1 -GameRoot "你的PEAK目录"
python tools/package.py
```

单独编 Java 桥：

```powershell
python source/MuoniumBridge/build.py --jdk "D:\Path\To\jdk-21"
```

## 游戏内使用

1. 主菜单 → 音乐播放器 → 顶栏 **MusicFree**
2. 填写插件路径或 URL
3. **加载并检查插件**（显示「已就绪：\<platform\>」）
4. 搜索 → 播放

插件需自行准备；本仓库不提供第三方插件下载地址。

## 常见问题

| 现象 | 处理 |
|------|------|
| 找不到 node | 安装 Node.js 18+ 并保证 `node -v` 可用 |
| 加载失败 | 看 `BepInEx/LogOutput.log` 中的插件错误信息 |
| 能搜不能播 | 插件 `getMediaSource` 或上游接口问题；部分格式需 MP3 |
| 界面仍是原版 LX | 未使用本源码编译的安装包，需重新 `build.ps1` + 完整安装 |
