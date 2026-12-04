# Dreamisle Jukebox（梦屿唱片机）

**Dreamisle Jukebox** 是一款面向 **Minecraft 26.3（Fabric）** 的纯客户端音乐联动模组。通过本地 WebSocket 协议与 Dreamisle 播放器的配套插件 **Dreamisle Link** 连接，将实时歌词、逐字卡拉 OK 扫色高亮、专辑封面切歌提示与无打扰播控面板直接融入游戏界面。

## 功能特性

- **游戏内唱片与歌词 HUD**：
  - 全透明无底框悬浮设计，默认停靠 **右上角**，支持一键切换 **左上角 / 右上角**。
  - 角落展示 `96×96` **旋转黑胶唱片**（后台合成 192×192 高清黑胶圆标，播放时平缓旋转、暂停时定格；无封面时显示原版音乐唱片物品图标），旁边紧邻随角落自适应对齐的实时歌词（左上角居左、右上角居右）。
  - 支持 **四行 / 双行歌词模式切换**（默认四行：上一句 + 逐字卡拉 OK 当前句 + 译文/下一句 + 下一句/下下句），以及切歌后 4.5 秒原版暖金色曲目提示。
  - 在按下 `F1` 隐藏 HUD 或打开播控面板时自动隐藏，不遮挡画面。
- **原版画风无暂停播控面板（`M`）**：
  - 使用原版 `popup/background` 窗口背景、`widget/slot_frame` 封面槽位、`icon/music_notes` 图标、原版 `Button` 与原生 `AbstractSliderButton` 滑块，与 Minecraft 原版设置界面风格完全统一；打开时**不会暂停游戏**。
  - 实时显示连接状态、专辑封面、歌名/歌手/专辑、当前歌词与播放进度。
  - 支持通过原版滑块拖动/点击跳转进度与调节音量，以及上一曲、播放/暂停、下一曲、循环模式切换与一键重连。
- **原生低开销连接**：使用 JDK 25 内置 `java.net.http.WebSocket`，零额外第三方网络依赖，断线后自动指数退避重连；封面 PNG 在后台线程解码，渲染线程安全上传并释放旧纹理。

## 运行环境

| 组件 | 要求 |
| --- | --- |
| Minecraft | `26.3`（纯客户端模组，无需服务端安装） |
| Fabric Loader | `>= 0.20.1` |
| Fabric API | `0.168.0+26.3` 或对应 26.3 版本 |
| Java | `Java 25+` |
| 音乐播放器 | Dreamisle + 已启用的 **Dreamisle Link** 插件 |

## 安装与使用

1. 在 **Dreamisle** 中安装并启用 **Dreamisle Link** 插件（默认监听 `ws://127.0.0.1:23761/ws`）。
2. 将构建好的 `dreamislejukebox-1.0.0.jar` 放入 `.minecraft/mods/` 目录（同时确保已安装对应版本的 Fabric API）。
3. 启动 Minecraft 26.3，模组会自动连接 Dreamisle Link；若 Dreamisle 稍后才启动，模组也会在后台自动重连。

## 默认快捷键

所有按键均可在游戏内 **选项 → 控制 → 按键绑定 → 梦屿唱片机** 中自定义：

| 默认按键 | 功能 |
| --- | --- |
| `M` | 打开 / 关闭梦屿播控面板 |
| `F8` | 开启 / 关闭游戏内歌词 HUD |
| `小键盘 5` | 播放 / 暂停 |
| `小键盘 4` | 上一曲 |
| `小键盘 6` | 下一曲 |

## 配置文件

首次运行后会自动生成配置文件：`.minecraft/config/dreamislejukebox.json`。

```json
{
  "host": "127.0.0.1",
  "port": 23761,
  "token": "",
  "hudEnabled": true,
  "hudPosition": "TOP_RIGHT",
  "lyricLines": 4,
  "showTranslation": true,
  "showTrackToast": true,
  "pauseOnExit": true
}
```

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `host` | `string` | `"127.0.0.1"` | Dreamisle Link 服务地址 |
| `port` | `number` | `23761` | Dreamisle Link 监听端口（需与插件配置一致） |
| `token` | `string` | `""` | 访问令牌（仅在 Dreamisle Link 开启令牌校验时填写） |
| `hudEnabled` | `boolean` | `true` | 是否显示游戏内唱片与歌词 HUD |
| `hudPosition` | `"TOP_LEFT" \| "TOP_RIGHT"` | `"TOP_RIGHT"` | HUD 停靠角落（左上角 / 右上角） |
| `lyricLines` | `2 \| 4` | `4` | HUD 显示歌词行数（可在播控面板一键切换双行 / 四行） |
| `showTranslation` | `boolean` | `true` | 是否在 HUD 显示歌词翻译（可在播控面板一键开关） |
| `showTrackToast` | `boolean` | `true` | 切歌后 4.5 秒是否以原版金色高亮曲名 |
| `pauseOnExit` | `boolean` | `true` | 退出 Minecraft 时自动向 Dreamisle 发送暂停播放指令 |

> 修改 `host`、`port` 或 `token` 后，可在游戏内按 `M` 打开播控面板点击 **「重连」** 立即生效。

## 从源码构建

本项目基于 Gradle + Fabric Loom（`1.19-SNAPSHOT`）构建，需使用 **JDK 25**：

```powershell
# Windows PowerShell 示例（请替换为本机 JDK 25 路径）
$env:JAVA_HOME = "C:\Program Files\Zulu\zulu-25"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
.\gradlew.bat build
```

构建完成后，成品模组位于 `build/libs/dreamislejukebox-1.0.0.jar`。

## 项目结构

```text
dreamisle-jukebox/
├── src/main/java/me/huanmeng/
│   └── DreamisleJukebox.java              # 模组 ID 与通用入口
├── src/client/java/me/huanmeng/client/
│   ├── DreamisleJukeboxClient.java        # 客户端入口、按键绑定与 HUD 注册
│   ├── DreamisleLinkClient.java           # WebSocket 协议客户端与断线重连
│   ├── PlayerSnapshot.java                # 不可变播放快照与进度插值
│   ├── CoverTextureCache.java             # 异步 PNG 解码与动态纹理缓存
│   ├── DreamisleHudRenderer.java          # 歌词胶囊 HUD 与切歌封面气泡渲染
│   ├── DreamisleControlScreen.java        # 无暂停游戏播控界面
│   └── JukeboxConfig.java                 # JSON 配置读写
├── src/main/resources/
│   ├── fabric.mod.json                    # Fabric 模组清单
│   └── assets/dreamislejukebox/lang/      # 中英文本地化文件（zh_cn / en_us）
├── LICENSE                                # MIT 许可证
└── README.md                              # 说明文档
```

## 开源协议

本项目基于 [MIT License](./LICENSE) 开源。
