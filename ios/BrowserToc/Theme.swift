import SwiftUI

enum BTTheme {
    static let bg = Color(hex: 0x0C0F14)
    static let bgDeep = Color(hex: 0x07090D)
    static let surface = Color(hex: 0x141923)
    static let surfaceElevated = Color(hex: 0x1C2331)
    static let textPrimary = Color(hex: 0xF8FAFC)
    static let textSecondary = Color(hex: 0x94A3B8)
    static let textMuted = Color(hex: 0x64748B)
    static let cyan = Color(hex: 0x06B6D4)
    static let indigo = Color(hex: 0x6366F1)
    static let purple = Color(hex: 0xA855F7)
    static let emerald = Color(hex: 0x10B981)
    static let emeraldText = Color(hex: 0x6EE7B7)
    static let danger = Color(hex: 0xF87171)
    static let border = Color.white.opacity(0.16)
    static let borderSubtle = Color.white.opacity(0.09)

    static let readerLightBg = Color(hex: 0xFBFBF9)
    static let readerLightText = Color(hex: 0x171717)
    static let readerLightMuted = Color(hex: 0x525252)
    static let readerSepiaBg = Color(hex: 0xF5EFE2)
    static let readerSepiaText = Color(hex: 0x3B2F20)
    static let readerSepiaMuted = Color(hex: 0x6E5C45)

    static let brandGradient = LinearGradient(
        colors: [cyan, indigo, purple],
        startPoint: .topLeading,
        endPoint: .bottomTrailing
    )
}

extension Color {
    init(hex: UInt32, opacity: Double = 1.0) {
        self.init(
            .sRGB,
            red: Double((hex >> 16) & 0xFF) / 255.0,
            green: Double((hex >> 8) & 0xFF) / 255.0,
            blue: Double(hex & 0xFF) / 255.0,
            opacity: opacity
        )
    }
}
