import SwiftUI

/**
 * Native SwiftUI RSS Reader Mode card supporting Dark / Light / Sepia themes,
 * S / M / L typography, hero images, and quick story actions.
 */
struct ReaderCardView: View {
    let article: FeedArticle
    let theme: ReaderTheme
    let fontSize: ReaderFontSize
    let isRead: Bool
    let isSaved: Bool
    let positionLabel: String
    let onOpenLiveWeb: () -> Void
    let onToggleSave: () -> Void
    let onToggleRead: () -> Void
    let onNextStory: () -> Void

    private var bgColor: Color {
        switch theme {
        case .dark: return BTTheme.bg
        case .light: return BTTheme.readerLightBg
        case .sepia: return BTTheme.readerSepiaBg
        }
    }

    private var cardBg: Color {
        switch theme {
        case .dark: return BTTheme.surface
        case .light: return Color.black.opacity(0.04)
        case .sepia: return Color(hex: 0xECE3D1)
        }
    }

    private var textColor: Color {
        switch theme {
        case .dark: return BTTheme.textPrimary
        case .light: return BTTheme.readerLightText
        case .sepia: return BTTheme.readerSepiaText
        }
    }

    private var mutedColor: Color {
        switch theme {
        case .dark: return BTTheme.textSecondary
        case .light: return BTTheme.readerLightMuted
        case .sepia: return BTTheme.readerSepiaMuted
        }
    }

    private var titleSize: CGFloat {
        switch fontSize {
        case .small: return 22
        case .medium: return 26
        case .large: return 30
        }
    }

    private var bodySize: CGFloat {
        switch fontSize {
        case .small: return 15
        case .medium: return 17.5
        case .large: return 20
        }
    }

    private var metaLine: String {
        var parts: [String] = []
        if article.publishedAtMs > 0 {
            parts.append(relativeDate(ms: article.publishedAtMs))
        }
        parts.append("\(max(1, article.readMinutes)) min read")
        parts.append(positionLabel)
        return parts.joined(separator: "  ·  ")
    }

    var body: some View {
        ScrollView(.vertical, showsIndicators: true) {
            VStack(alignment: .leading, spacing: 18) {
                // Header metadata row
                HStack(spacing: 10) {
                    Text(article.sourceTitle)
                        .font(.system(size: 12, weight: .bold))
                        .foregroundColor(.white)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(BTTheme.brandGradient)
                        .clipShape(Capsule())

                    if isRead {
                        Label("Read", systemImage: "checkmark.circle.fill")
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundColor(BTTheme.emerald)
                    }

                    Spacer()

                    if isSaved {
                        Image(systemName: "bookmark.fill")
                            .font(.system(size: 13))
                            .foregroundColor(BTTheme.indigo)
                    }
                }

                Text(metaLine)
                    .font(.system(size: 12, weight: .medium))
                    .foregroundColor(mutedColor)

                // Headline
                Text(article.title)
                    .font(.system(size: titleSize, weight: .bold, design: .serif))
                    .foregroundColor(textColor)
                    .lineSpacing(4)
                    .fixedSize(horizontal: false, vertical: true)

                // Optional hero image
                if let urlStr = article.imageUrl, let url = URL(string: urlStr) {
                    AsyncImage(url: url) { phase in
                        switch phase {
                        case .success(let image):
                            image
                                .resizable()
                                .aspectRatio(contentMode: .fit)
                                .frame(maxWidth: .infinity, maxHeight: 340)
                                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                        case .empty:
                            RoundedRectangle(cornerRadius: 16, style: .continuous)
                                .fill(cardBg)
                                .frame(height: 180)
                                .overlay(ProgressView().tint(mutedColor))
                        case .failure:
                            EmptyView()
                        @unknown default:
                            EmptyView()
                        }
                    }
                }

                // Body summary
                if !article.summary.isEmpty {
                    Text(article.summary)
                        .font(.system(size: bodySize, weight: .regular))
                        .foregroundColor(textColor.opacity(theme == .dark ? 0.92 : 0.96))
                        .lineSpacing(bodySize * 0.42)
                        .fixedSize(horizontal: false, vertical: true)
                } else {
                    Text("This feed item doesn't include preview text. Open the live webpage to read or play it directly.")
                        .font(.system(size: bodySize - 1))
                        .foregroundColor(mutedColor)
                        .italic()
                }

                Divider()
                    .background(mutedColor.opacity(0.25))
                    .padding(.vertical, 4)

                // Primary CTA row
                VStack(spacing: 10) {
                    Button(action: onOpenLiveWeb) {
                        HStack(spacing: 8) {
                            Image(systemName: "safari")
                            Text("Open Live Web")
                                .font(.system(size: 15, weight: .semibold))
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 13)
                        .background(BTTheme.brandGradient)
                        .foregroundColor(.white)
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }

                    HStack(spacing: 10) {
                        Button(action: onToggleSave) {
                            HStack(spacing: 6) {
                                Image(systemName: isSaved ? "bookmark.fill" : "bookmark")
                                Text(isSaved ? "Saved" : "Save")
                                    .font(.system(size: 14, weight: .semibold))
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 11)
                            .background(cardBg)
                            .foregroundColor(isSaved ? BTTheme.indigo : textColor)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        }

                        Button(action: onToggleRead) {
                            HStack(spacing: 6) {
                                Image(systemName: isRead ? "checkmark.circle.fill" : "checkmark.circle")
                                Text(isRead ? "Read" : "Mark Read")
                                    .font(.system(size: 14, weight: .semibold))
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 11)
                            .background(isRead ? BTTheme.emerald.opacity(0.2) : cardBg)
                            .foregroundColor(isRead ? BTTheme.emerald : textColor)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        }

                        Button(action: onNextStory) {
                            HStack(spacing: 6) {
                                Text("Next")
                                    .font(.system(size: 14, weight: .semibold))
                                Image(systemName: "chevron.down")
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 11)
                            .background(cardBg)
                            .foregroundColor(textColor)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        }
                    }
                }

                // Bottom breathing room so controls never crowd final lines
                Spacer(minLength: 92)
            }
            .padding(.horizontal, 22)
            .padding(.top, 52)
            .frame(maxWidth: 740)
            .frame(maxWidth: .infinity)
        }
        .background(bgColor.ignoresSafeArea())
    }

    private func relativeDate(ms: Double) -> String {
        let diff = max(0, Date().timeIntervalSince1970 - (ms / 1000.0))
        if diff < 3600 { return "\(max(1, Int(diff / 60)))m ago" }
        if diff < 86400 { return "\(Int(diff / 3600))h ago" }
        if diff < 604800 { return "\(Int(diff / 86400))d ago" }
        let df = DateFormatter()
        df.dateStyle = .medium
        df.timeStyle = .none
        return df.string(from: Date(timeIntervalSince1970: ms / 1000.0))
    }
}
