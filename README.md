# Alti（海拔）

一款为 iPhone 设计的原生 SwiftUI 海拔仪表盘工具，采用 **Apple 原生「指南针」极简深色风格**，融合 **GPS 卫星海拔 + iPhone 气压计传感器 + 全球 DEM 地形高程校准**。

## 核心特性

- **多传感器智能融合**
  - 读取 `CoreLocation` 实时 GPS 海拔、垂直精度、经纬度与指南针航向。
  - 读取 `CoreMotion` (`CMAltimeter`) 实时大气压（`hPa`）、相对高度变化（厘米级响应，上下楼梯实时变化）与 iOS 15+ 硬件绝对海拔。
  - 当室内/峡谷 GPS 垂直信号较弱时，自动结合地图 DEM 地形高程兜底并锚定气压计基准。
- **地图 3D 地形高程探索与一键校准**
  - 内置深色 3D Apple Maps（支持标准 / 卫星混合切换）。
  - 全屏模式提供屏幕中央精密十字准星，拖动地图即可查询地球上任意坐标的 DEM 地形高程（Open-Meteo Copernicus 90m 主源 + Open-Elevation 备用源，带空间缓存），并支持**一键以此点高程校准气压计**。
  - 自动估算 **离地高度（AGL）**（当前融合海拔 - 地面地形高程）。
- **专业校准面板**
  - 一键用当前地图地形高程校准
  - 一键用高精度 GPS 读数校准
  - 手动输入已知海拔（如山顶界碑读数）
  - 手动调节海平面参考气压 **QNH（hPa）** 并实时预览气压高度公式结果
- **Apple 指南针极简 OLED 深色界面**
  - 纯黑 OLED 背景、超大等宽数字读数、随海拔丝滑滚动的精密动态刻度标尺、红色指南针指针、高对比度信号精度状态胶囊、米 / 英尺与度分秒 / 十进制一键切换、Taptic 触感反馈。
- **模拟器友好**
  - 真机自动接入真实硬件；在 Xcode Simulator 中自动启用演示传感器数据，方便无真机时预览和调试 UI。

## 在 Mac 上用 Xcode 编译运行

1. 克隆仓库并在 Mac 上直接双击打开 `Alti.xcodeproj`（无需额外安装依赖或第三方 API Key）。
2. 在左侧项目导航栏选中 **Alti** → **Signing & Capabilities**：
   - 将 **Team** 切换为你自己的 Apple ID（Personal Team 即可免费真机调试）。
   - 如提示 Bundle Identifier 冲突，将 `com.alti.app` 改为你的唯一标识（如 `com.yourname.alti`）。
3. 用数据线或无线调试连接 iPhone（iOS 17.0+），按 `⌘R` 编译安装。
   > 若希望直接用 XcodeGen 重新生成工程文件，可安装 `brew install xcodegen` 后执行 `xcodegen generate`。

## 应用图标（iOS 18 深浅双色 + Liquid Glass）

- **iOS 18 浅色 / 深色 / 着色（默认生效）**：位于 `Alti/Resources/Assets.xcassets/AppIcon.appiconset/`，已按 Apple HIG 配齐 `AppIcon-Light.png`（不透明 RGB）、`AppIcon-Dark.png`（透明底 RGBA，自动承接系统深色底座）、`AppIcon-Tinted.png`（高对比灰度）与标准 `Contents.json`，Xcode 16 / 26 开箱即用。
- **iOS 26 Liquid Glass 多层矢量包**：位于 `Alti/Resources/Alti.icon/`（包含 `icon.json` 与 3 层纯矢量 SVG：`peak-rear.svg`、`peak-front.svg`、`apex-datum.svg`）。
  - 在 Mac 上可直接用 Apple **Icon Composer** 打开微调折射、高光与模糊材质：`open -a "Icon Composer" Alti/Resources/Alti.icon`。
  - 若使用 **Xcode 26** 构建 iOS 26 原生动态液态玻璃图标，可将 `Alti.icon` 拖入 Xcode 工程并将 Target 的 `App Icon` 名称设为 `Alti`。

## 项目结构

```text
Alti/
├── Alti.xcodeproj/          # 开箱即用的 Xcode 工程
├── project.yml              # XcodeGen 工程声明
├── Alti/
│   ├── App/                 # App 入口
│   ├── Models/              # 单位、坐标格式、数据源、校准与快照模型
│   ├── Services/            # 气压数学公式、CoreLocation、CoreMotion、DEM 地形高程服务
│   ├── ViewModels/          # 传感器融合与校准核心状态机
│   ├── Views/               # 主屏、动态刻度标尺、3D 地图选点、校准弹窗
│   └── Resources/           # Assets.xcassets
├── AltiTests/               # 单元测试（气压公式、高程缓存与降级、融合校准逻辑）
└── .github/workflows/       # macOS Runner 自动编译与单测 CI
```

## 后续可迭代方向

- `v1.1` **历史海拔曲线 & 登高统计**：记录本次行程最高点、最低点、累计爬升与 Swift Charts 实时高度折线图。
- `v1.2` **海拔打卡点收藏**：使用 SwiftData 本地保存山顶/观景台打卡记录并生成分享卡片。
- `v1.3` **锁屏小组件 & 灵动岛 (WidgetKit / Live Activities)**：登山时无需解锁手机即可查看实时海拔与爬升。
- `v1.4` **Apple Watch 伴侣端**：WatchOS 独立气压计表盘。
