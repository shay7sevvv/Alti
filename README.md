# Alti（海拔） — iOS & Android 原生海拔仪表盘

跨平台原生海拔仪工程，融合 **GPS 卫星海拔 + 手机气压计传感器 + 全球 DEM 地形高程校准**，双端各自严格遵循其平台最新官方设计语言：

- **iOS 版 (`Alti.xcodeproj`)**：SwiftUI + **Apple iOS 26 Liquid Glass** 设计规范（导航与交互控制层采用原生 `GlassEffectContainer` / `.glassEffect()` / `.buttonStyle(.glass)` 与半屏浮动玻璃 Sheet，内容层保持 OLED 指南针高对比，自动向下兼容 Xcode 16 / iOS 17–18）。
- **Android 版 (`android/`)**：Kotlin + Jetpack Compose + **Material 3 (Material You)** 设计规范（Android 12+ 动态取色 Dynamic Color、Tonal Surface 层级、Edge-to-Edge、`CenterAlignedTopAppBar`、`SingleChoiceSegmentedButtonRow`、`NavigationBar`、`ExtendedFloatingActionButton`、`ModalBottomSheet` 与自适应单色主题图标）。

---

## 核心特性（iOS & Android 全功能对齐）

- **多传感器智能融合**
  - 读取 GPS 实时海拔、垂直/水平精度、经纬度与指南针航向（Android 14+ 自动优先读取均海平面 MSL 海拔）。
  - 读取手机内置气压计（iOS `CMAltimeter` / Android `Sensor.TYPE_PRESSURE`）实时大气压（`hPa`）与相对高度变化，上下楼梯实时响应。
  - 室内/峡谷 GPS 垂直精度不足时，自动结合地形 DEM 高程兜底并锚定气压计，同时估算 **离地高度（AGL）**。
- **前后置海拔 & GPS 水印相机（Android CameraX + iOS AVFoundation）**
  - 支持后置主摄与前置自拍一键切换、后置闪光灯循环、点击画面对焦测光；前置自拍自动保证水印文字正向不镜像。
  - 取景器实时所见即所得，一键切换「极简悬浮 / 画廊底栏 / 户外胶囊」3 套水印风格，支持自由开关时间戳与航向。
  - 拍完自动保存至系统相册（`Pictures/Alti` / iOS 照片），并同步写入标准 WGS-84 EXIF 经纬度与海拔标签，左下角缩略图可点击大图查看与系统分享。
  - 仅在拍照页激活相机硬件，关闭页面即刻释放，严格零后台耗电。
- **地图地形选点与一键校准**
  - 免第三方付费 API Key：内置 **Open-Meteo Copernicus 90m DEM**（主源）+ **Open-Elevation**（备用源）+ 40m 空间缓存。
  - iOS 采用深色 3D Apple Maps；Android 支持 **OpenTopoMap 等高线地形 / Esri 卫星影像 / 暗色底图**三图层切换；双端均支持拖动屏幕中央十字准星查询全球任意点地形高程并**一键校准气压计**。
- **省电桌面小组件（iOS WidgetKit + Android Material 3 AppWidget）**
  - 平时桌面静止只读本地缓存（`0%` 后台定位耗电），轻点右上角刷新按钮执行单次定位（最多 7 秒拿完即停）+ 地形高程兜底。
  - iOS 支持主屏 2×2 / 4×2 与锁屏圆形/矩形；Android 支持 Material You 壁纸动态取色、2×2 / 4×2 自适应排版与主流国产 ROM（ColorOS / HyperOS / OriginOS / HarmonyOS / One UI）一键添加引导。
- **专业校准面板**
  - 一键用当前地图地形高程校准 / 一键用 GPS 读数校准
  - 手动输入已知海拔（如山顶界碑）
  - 手动调节海平面参考气压 **QNH（960–1050 hPa）** 并实时预览气压高度公式推算结果

---

## 应用图标：方案 A「海平面玻璃切片」（Sea-Level Glass Cut）

以「海平面以上的垂直高度」为极简视觉隐喻：建筑折面山峰从通栏磨砂液态玻璃海平面中升起，水下山体自然折射雾化，朱红海拔标尺从海平面零点直指峰顶基准点。

- **iOS 18 浅色 / 深色 / 着色**：位于 `Alti/Resources/Assets.xcassets/AppIcon.appiconset/`（`AppIcon-Light.png` 不透明 RGB、`AppIcon-Dark.png` 透明底 RGBA、`AppIcon-Tinted.png` 四阶灰度 + 标准 `Contents.json`）。
- **iOS 26 Liquid Glass 多层源包**：位于 `Alti/Resources/Alti.icon/`（`icon.json` + 4 层矢量 SVG：`peak-body.svg`、`peak-shade.svg`、`sea-level-glass.svg`、`altitude-datum.svg`）。
  - 在 Mac 上执行 `open -a "Icon Composer" Alti/Resources/Alti.icon` 可直接微调实时液态玻璃折射与高光；
  - 在 **Xcode 26** 中将 `Alti.icon` 拖入工程并将 Target 的 App Icon 设为 `Alti` 即可启用系统原生动态玻璃渲染。
- **Android Material You 自适应图标**：位于 `android/app/src/main/res/mipmap-anydpi-v26/` 与 `drawable/ic_launcher_*.xml`，完整支持圆/方裁切与 Android 13+ 单色主题图标（`monochrome`）。

---

## 编译与运行

### iOS（Mac + Xcode 16 / 26）

```bash
git clone https://github.com/shay7sevvv/Alti.git
open Alti/Alti.xcodeproj
```

1. 选中 **Alti** Target → **Signing & Capabilities**，选择你的 Apple ID Team。
2. 如提示 Bundle ID 冲突，将 `com.alti.app` 改为你的唯一标识。
3. 连接 iPhone（iOS 17.0+，iOS 26 上自动启用原生 Liquid Glass）按 `⌘R` 运行。

### Android（Android Studio 或命令行 Gradle）

```bash
cd Alti/android
./gradlew testDebugUnitTest   # 运行全部 JUnit 单元测试
./gradlew assembleDebug       # 编译 app-debug.apk
```

生成的安装包位于 `android/app/build/outputs/apk/debug/app-debug.apk`，也可直接用 Android Studio 打开 `Alti/android` 目录真机调试。

---

## 项目结构

```text
Alti/
├── Alti.xcodeproj/                # iOS Xcode 工程（开箱即用）
├── project.yml                    # iOS XcodeGen 声明
├── Alti/                          # iOS SwiftUI 源码（含 LiquidGlass 设计系统与 Alti.icon）
├── AltiTests/                     # iOS XCTest 单元测试
├── android/                       # Android Kotlin + Jetpack Compose Material 3 工程
│   ├── app/src/main/java/com/alti/android/
│   │   ├── model/                 # 数据模型（单位、坐标、校准、快照）
│   │   ├── data/                  # 气压公式、DEM 仓储、GPS/气压计/指南针传感器控制器
│   │   └── ui/                    # Material 3 主题、ViewModel、海拔仪/地形图/校准 BottomSheet
│   └── app/src/test/              # Android JUnit 单元测试
└── .github/workflows/
    ├── ios-ci.yml                 # macOS Xcode 自动编译与单测 CI
    └── android-ci.yml             # Ubuntu Gradle 单测 + APK 构建 CI
```
