import SwiftUI

/// 集中封装 Apple iOS 26 Liquid Glass 交互与材质规范：
/// - 在 Xcode 26 (Swift 6.2+) / iOS 26+ 上调用系统原生 `GlassEffectContainer`、`.glassEffect(_:in:)`、
///   `.buttonStyle(.glass)` / `.buttonStyle(.glassProminent)`、`.glassEffectID(_:in:)` 与原生浮动玻璃 Sheet；
/// - 在 Xcode 16 / iOS 17–18 上自动优雅降级为 `.ultraThinMaterial` + 细高光边 + 弹性按压反馈。

// MARK: - Container (分组渲染 + 邻近融合形变)

struct AdaptiveGlassContainer<Content: View>: View {
    let spacing: CGFloat
    @ViewBuilder let content: () -> Content

    init(spacing: CGFloat = 12, @ViewBuilder content: @escaping () -> Content) {
        self.spacing = spacing
        self.content = content
    }

    var body: some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            GlassEffectContainer(spacing: spacing) {
                content()
            }
        } else {
            content()
        }
        #else
        content()
        #endif
    }
}

// MARK: - Fallback Interactive Press Feedback (iOS 17–18)

struct LiquidGlassFallbackButtonStyle: ButtonStyle {
    let prominent: Bool
    let tint: Color

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.96 : 1.0)
            .opacity(configuration.isPressed ? 0.88 : 1.0)
            .animation(.spring(response: 0.24, dampingFraction: 0.72), value: configuration.isPressed)
    }
}

// MARK: - View Modifiers

extension View {
    /// 胶囊形交互式 Liquid Glass 控件（用于浮动按钮、状态胶囊、地图浮标）
    @ViewBuilder
    func adaptiveGlassCapsule(
        interactive: Bool = false,
        tint: Color? = nil,
        clear: Bool = false
    ) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            let base: Glass = clear ? .clear : .regular
            let tinted: Glass = tint.map { base.tint($0) } ?? base
            let finalGlass: Glass = interactive ? tinted.interactive() : tinted
            self.glassEffect(finalGlass, in: Capsule())
        } else {
            self.fallbackGlassBackground(shape: Capsule(), tint: tint)
        }
        #else
        self.fallbackGlassBackground(shape: Capsule(), tint: tint)
        #endif
    }

    /// 圆形交互式 Liquid Glass 控件（用于悬浮图标按钮，如关闭、定位回中）
    @ViewBuilder
    func adaptiveGlassCircle(
        interactive: Bool = true,
        tint: Color? = nil,
        clear: Bool = false
    ) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            let base: Glass = clear ? .clear : .regular
            let tinted: Glass = tint.map { base.tint($0) } ?? base
            let finalGlass: Glass = interactive ? tinted.interactive() : tinted
            self.glassEffect(finalGlass, in: Circle())
        } else {
            self.fallbackGlassBackground(shape: Circle(), tint: tint)
        }
        #else
        self.fallbackGlassBackground(shape: Circle(), tint: tint)
        #endif
    }

    /// 同心圆角矩形 Liquid Glass 面板（用于地图浮动 HUD 等较大控制浮层）
    @ViewBuilder
    func adaptiveGlassPanel(
        cornerRadius: CGFloat = 28,
        interactive: Bool = false,
        tint: Color? = nil
    ) -> some View {
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            let base: Glass = .regular
            let tinted: Glass = tint.map { base.tint($0) } ?? base
            let finalGlass: Glass = interactive ? tinted.interactive() : tinted
            self.glassEffect(finalGlass, in: shape)
        } else {
            self.fallbackGlassBackground(shape: shape, tint: tint)
        }
        #else
        self.fallbackGlassBackground(shape: shape, tint: tint)
        #endif
    }

    /// 为参与容器形变过渡的玻璃元素绑定唯一 ID
    @ViewBuilder
    func adaptiveGlassID<ID: Hashable & Sendable>(_ id: ID, in namespace: Namespace.ID) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            self.glassEffectID(id, in: namespace)
        } else {
            self
        }
        #else
        self
        #endif
    }

    /// iOS 26 原生 Liquid Glass 按钮样式（自动获得流体按压缩放与实时镜面高光）
    @ViewBuilder
    func adaptiveGlassButton(prominent: Bool = false, tint: Color? = nil) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            if prominent {
                if let tint {
                    self.buttonStyle(.glassProminent).tint(tint)
                } else {
                    self.buttonStyle(.glassProminent)
                }
            } else {
                if let tint {
                    self.buttonStyle(.glass).tint(tint)
                } else {
                    self.buttonStyle(.glass)
                }
            }
        } else {
            self.buttonStyle(LiquidGlassFallbackButtonStyle(prominent: prominent, tint: tint ?? .white))
        }
        #else
        self.buttonStyle(LiquidGlassFallbackButtonStyle(prominent: prominent, tint: tint ?? .white))
        #endif
    }

    /// 遵循 Apple iOS 26 Sheet 规范：在 iOS 26 上不覆盖原生半屏浮动 Liquid Glass 背景，
    /// 仅在旧系统上回退深色底板以保持 OLED 高对比度。
    @ViewBuilder
    func adaptiveSheetCanvas() -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            self
        } else {
            self.background(Color.black.ignoresSafeArea())
        }
        #else
        self.background(Color.black.ignoresSafeArea())
        #endif
    }

    private func fallbackGlassBackground<S: InsettableShape>(shape: S, tint: Color?) -> some View {
        self
            .background {
                ZStack {
                    shape.fill(.ultraThinMaterial)
                    if let tint {
                        shape.fill(tint.opacity(0.16))
                    }
                }
            }
            .overlay(
                shape.strokeBorder(
                    LinearGradient(
                        colors: [Color.white.opacity(0.24), Color.white.opacity(0.06)],
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    ),
                    lineWidth: 0.75
                )
            )
    }
}
