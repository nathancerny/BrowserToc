import SwiftUI
import UIKit

/**
 * Root view for BrowserToc:
 * - Renders native RSS Reader Mode cards for RSS decks and clean WKWebViews for Web/Game decks (or when toggled to Live Web).
 * - Non-blocking floating controls: Bubble (collapsible draggable B icon), Side Rail, or Gestures Only.
 * - Zero third-party JS injection.
 */
struct ContentView: View {
    @EnvironmentObject private var store: DeckStore
    @StateObject private var webManager = WebViewManager()

    private let rssRepo = RssRepository()

    @State private var articles: [FeedArticle] = []
    @State private var isFetchingFeed: Bool = false
    @State private var currentIndex: Int = 0
    @State private var showLiveWeb: Bool = false
    @State private var adHocUrl: String? = nil
    @State private var adHocTitle: String = "Web Page"

    @State private var animTrigger: Int = 0
    @State private var lastOffset: Int = 0

    @State private var controlsExpanded: Bool = false
    @State private var hubPresented: Bool = false
    @State private var sharePayload: ShareItem? = nil

    @State private var flashText: String? = nil
    @State private var flashTask: Task<Void, Never>? = nil
    @State private var collapseTask: Task<Void, Never>? = nil

    @State private var bubbleDragOffset: CGSize = .zero
    @State private var isDraggingBubble: Bool = false
    @State private var railDragY: CGFloat = 0

    private var activeDeck: Deck { store.activeDeck }
    private var isRssDeck: Bool { activeDeck.kind == .rss && adHocUrl == nil }

    private var itemCount: Int {
        if adHocUrl != nil { return 1 }
        return isRssDeck ? articles.count : activeDeck.sources.count
    }

    private var currentArticle: FeedArticle? {
        guard isRssDeck, !articles.isEmpty else { return nil }
        return articles[safeIndex(currentIndex, count: articles.count)]
    }

    private var currentSource: DeckSource? {
        guard !isRssDeck, adHocUrl == nil, !activeDeck.sources.isEmpty else { return nil }
        return activeDeck.sources[safeIndex(currentIndex, count: activeDeck.sources.count)]
    }

    private var activeKey: String {
        if adHocUrl != nil { return "adhoc" }
        if let a = currentArticle { return "art:\(a.id)" }
        if let s = currentSource { return "src:\(s.id)" }
        return "empty"
    }

    private var activeUrl: String {
        if let u = adHocUrl { return u }
        if let a = currentArticle { return a.link }
        if let s = currentSource { return s.url }
        return ""
    }

    private var activeTitle: String {
        if adHocUrl != nil { return adHocTitle }
        if let a = currentArticle { return a.title }
        if let s = currentSource { return s.title }
        return activeDeck.title
    }

    private var activeSourceLabel: String {
        if adHocUrl != nil { return SiteAccounts.extractHost(adHocUrl ?? "") ?? "Web" }
        if let a = currentArticle { return a.sourceTitle }
        return activeDeck.title
    }

    private var showingReaderCard: Bool {
        isRssDeck && !showLiveWeb && currentArticle != nil
    }

    private var currentDoneId: String {
        if let a = currentArticle { return "art:\(a.id)" }
        if let s = currentSource { return "src:\(s.id)" }
        return activeKey
    }

    var body: some View {
        GeometryReader { geo in
            ZStack {
                BTTheme.bg.ignoresSafeArea()

                // Main content stage
                stageContent
                    .ignoresSafeArea(edges: .bottom)

                // Thin top web loading bar
                if (!showingReaderCard && webManager.isLoading) || isFetchingFeed {
                    VStack {
                        ProgressView(value: isFetchingFeed ? nil : max(0.08, webManager.currentProgress))
                            .progressViewStyle(.linear)
                            .tint(BTTheme.cyan)
                            .frame(height: 3)
                        Spacer()
                    }
                    .ignoresSafeArea(edges: .top)
                }

                // Subtle top grab handle (tap = wake controls, drag vertically = next/prev)
                VStack {
                    topGrabHandle
                        .padding(.top, max(6, geo.safeAreaInsets.top > 0 ? 2 : 6))
                    Spacer()
                }

                // Brief flash title pill on switch
                if let text = flashText {
                    VStack {
                        Text(text)
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundColor(BTTheme.textPrimary)
                            .lineLimit(1)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                            .background(Color(hex: 0x0C0F14, opacity: 0.90))
                            .overlay(Capsule().stroke(BTTheme.border, lineWidth: 1))
                            .clipShape(Capsule())
                            .padding(.top, 42)
                            .transition(.opacity.combined(with: .move(edge: .top)))
                        Spacer()
                    }
                    .allowsHitTesting(false)
                }

                // Dismiss scrim when floating bubble/rail is expanded
                if controlsExpanded && store.settings.controlsMode != .gesturesOnly {
                    Color.black.opacity(0.001)
                        .ignoresSafeArea()
                        .onTapGesture {
                            withAnimation(.spring(response: 0.24, dampingFraction: 0.85)) {
                                controlsExpanded = false
                            }
                            cancelCollapse()
                        }
                }

                // Floating controls layer (100% pass-through everywhere else!)
                controlsOverlay(in: geo)

                // First-run hint banner
                if !store.settings.showHintSeen && !hubPresented {
                    VStack {
                        Spacer()
                        HStack(spacing: 10) {
                            Image(systemName: "hand.draw.fill")
                                .foregroundColor(BTTheme.cyan)
                            Text("Swipe with 2 fingers or tap the B bubble to flip cards")
                                .font(.system(size: 13, weight: .medium))
                                .foregroundColor(BTTheme.textPrimary)
                            Spacer()
                            Button("Got it") {
                                store.settings.showHintSeen = true
                                store.saveSettings()
                            }
                            .font(.system(size: 12, weight: .bold))
                            .foregroundColor(BTTheme.cyan)
                        }
                        .padding(.horizontal, 14)
                        .padding(.vertical, 12)
                        .background(Color(hex: 0x141923, opacity: 0.96))
                        .overlay(RoundedRectangle(cornerRadius: 14).stroke(BTTheme.border, lineWidth: 1))
                        .clipShape(RoundedRectangle(cornerRadius: 14))
                        .padding(.horizontal, 16)
                        .padding(.bottom, max(24, geo.safeAreaInsets.bottom + 12))
                    }
                    .transition(.opacity.combined(with: .move(edge: .bottom)))
                }
            }
        }
        .onAppear {
            configureWebManager()
            loadActiveDeck()
        }
        .onChange(of: store.activeDeckId) { _ in
            adHocUrl = nil
            showLiveWeb = false
            currentIndex = 0
            loadActiveDeck()
        }
        .sheet(isPresented: $hubPresented) {
            HubSheet(
                activeDeck: activeDeck,
                activeTitle: activeTitle,
                activeUrl: activeUrl,
                activeSourceLabel: activeSourceLabel,
                articles: articles,
                isFetchingFeed: isFetchingFeed,
                showingLiveWeb: !showingReaderCard,
                onSelectDeck: { deckId in
                    adHocUrl = nil
                    showLiveWeb = false
                    store.setActiveDeck(deckId)
                    hubPresented = false
                },
                onSelectArticle: { idx in
                    adHocUrl = nil
                    showLiveWeb = false
                    currentIndex = idx
                    animTrigger += 1
                    hubPresented = false
                    triggerFlash(activeTitle)
                },
                onSelectSource: { idx in
                    adHocUrl = nil
                    showLiveWeb = true
                    currentIndex = idx
                    animTrigger += 1
                    hubPresented = false
                    triggerFlash(activeTitle)
                },
                onOpenAdHoc: { urlString, title in
                    openAdHoc(url: urlString, title: title)
                    hubPresented = false
                },
                onRefreshDeck: {
                    if isRssDeck {
                        Task { await fetchRss(deck: activeDeck, force: true) }
                    } else {
                        webManager.reload(key: activeKey)
                    }
                },
                onReloadDomain: { domain in
                    webManager.reloadDomain(domain)
                },
                onApplyUaAll: {
                    webManager.applyUaAll()
                },
                onShareText: { text in
                    hubPresented = false
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
                        sharePayload = ShareItem(text: text)
                    }
                }
            )
            .environmentObject(store)
        }
        .sheet(item: $sharePayload) { item in
            ActivityShareSheet(items: [item.text])
        }
    }

    @ViewBuilder
    private var stageContent: some View {
        if let art = currentArticle, showingReaderCard {
            ReaderCardView(
                article: art,
                theme: store.settings.readerTheme,
                fontSize: store.settings.readerFontSize,
                isRead: store.isDone(currentDoneId),
                isSaved: store.isBookmarked(art.link),
                positionLabel: "\(safeIndex(currentIndex, count: articles.count) + 1) / \(articles.count)",
                onOpenLiveWeb: {
                    showLiveWeb = true
                    store.recordHistory(title: art.title, url: art.link, source: art.sourceTitle)
                    triggerFlash("Live Web · \(art.sourceTitle)")
                },
                onToggleSave: {
                    let saved = store.toggleBookmark(title: art.title, url: art.link, source: art.sourceTitle)
                    haptic(.light)
                    triggerFlash(saved ? "Saved bookmark" : "Removed bookmark")
                },
                onToggleRead: {
                    let done = store.toggleDone(currentDoneId)
                    haptic(.medium)
                    triggerFlash(done ? "Marked read" : "Marked unread")
                },
                onNextStory: {
                    navigate(offset: 1)
                }
            )
            .simultaneousGesture(
                DragGesture(minimumDistance: 40)
                    .onEnded { value in
                        // Two-finger swipe is on UIKit stage; on reader cards allow quick horizontal-free flicks near top/bottom handled via grab handle or buttons
                        let dy = value.translation.height
                        let dx = value.translation.width
                        if abs(dx) > abs(dy) * 1.6 && abs(dx) > 90 {
                            navigate(offset: dx < 0 ? 1 : -1)
                        }
                    }
            )
            .id("reader-\(art.id)")
            .transition(.opacity.combined(with: .move(edge: lastOffset >= 0 ? .bottom : .top)))
        } else if !activeUrl.isEmpty {
            let wv = webManager.webView(for: activeKey, url: activeUrl, makeActive: true)
            ZStack {
                StageContainer(
                    activeWebView: wv,
                    animationTrigger: animTrigger,
                    lastOffset: lastOffset,
                    swipeDownForNext: store.settings.swipeDownForNext,
                    twoFingerSwipeEnabled: store.settings.twoFingerSwipe,
                    onNavigate: { offset in
                        navigate(offset: offset)
                    }
                )

                if let err = webManager.errorMessage {
                    VStack(spacing: 14) {
                        Image(systemName: "wifi.exclamationmark")
                            .font(.system(size: 38))
                            .foregroundColor(BTTheme.cyan)
                        Text("Couldn't load page")
                            .font(.system(size: 18, weight: .bold))
                            .foregroundColor(BTTheme.textPrimary)
                        Text(err)
                            .font(.system(size: 13))
                            .foregroundColor(BTTheme.textSecondary)
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, 28)
                        HStack(spacing: 12) {
                            Button("Retry") {
                                webManager.reload(key: activeKey)
                            }
                            .padding(.horizontal, 18)
                            .padding(.vertical, 10)
                            .background(BTTheme.brandGradient)
                            .foregroundColor(.white)
                            .clipShape(Capsule())

                            if isRssDeck && currentArticle != nil {
                                Button("Reader Mode") {
                                    showLiveWeb = false
                                }
                                .padding(.horizontal, 18)
                                .padding(.vertical, 10)
                                .background(BTTheme.surfaceElevated)
                                .foregroundColor(BTTheme.textPrimary)
                                .clipShape(Capsule())
                            }
                        }
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(BTTheme.bg.opacity(0.95))
                }
            }
        } else {
            // Loading / Empty state
            VStack(spacing: 16) {
                if isFetchingFeed {
                    ProgressView()
                        .scaleEffect(1.3)
                        .tint(BTTheme.cyan)
                    Text("Loading \(activeDeck.title)…")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundColor(BTTheme.textPrimary)
                    Text("Fetching fresh RSS items")
                        .font(.system(size: 13))
                        .foregroundColor(BTTheme.textSecondary)
                } else {
                    Image(systemName: "tray")
                        .font(.system(size: 40))
                        .foregroundColor(BTTheme.textMuted)
                    Text("No items in this deck yet")
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundColor(BTTheme.textPrimary)
                    HStack(spacing: 12) {
                        Button("Refresh") {
                            loadActiveDeck()
                        }
                        .padding(.horizontal, 18)
                        .padding(.vertical, 10)
                        .background(BTTheme.brandGradient)
                        .foregroundColor(.white)
                        .clipShape(Capsule())

                        Button("Open Decks") {
                            hubPresented = true
                        }
                        .padding(.horizontal, 18)
                        .padding(.vertical, 10)
                        .background(BTTheme.surfaceElevated)
                        .foregroundColor(BTTheme.textPrimary)
                        .clipShape(Capsule())
                    }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(BTTheme.bg)
        }
    }

    private var topGrabHandle: some View {
        Capsule()
            .fill(Color.white.opacity(0.32))
            .frame(width: 58, height: 5)
            .frame(width: 120, height: 26)
            .contentShape(Rectangle())
            .onTapGesture {
                if store.settings.controlsMode == .gesturesOnly {
                    hubPresented = true
                } else {
                    withAnimation(.spring(response: 0.25, dampingFraction: 0.85)) {
                        controlsExpanded.toggle()
                    }
                    if controlsExpanded { scheduleCollapse() }
                }
            }
            .gesture(
                DragGesture(minimumDistance: 22)
                    .onEnded { value in
                        let dy = value.translation.height
                        if abs(dy) > 36 {
                            let next = store.settings.swipeDownForNext ? (dy > 0 ? 1 : -1) : (dy < 0 ? 1 : -1)
                            navigate(offset: next)
                        }
                    }
            )
    }

    @ViewBuilder
    private func controlsOverlay(in geo: GeometryProxy) -> some View {
        let onRight = store.settings.bubbleRightEdge
        let margin: CGFloat = 12
        let baseY = max(geo.safeAreaInsets.top + 54, min(geo.size.height - geo.safeAreaInsets.bottom - 140, geo.size.height * store.settings.bubbleYFraction))

        switch store.settings.controlsMode {
        case .gesturesOnly:
            // Minimal corner chip so user is never trapped
            VStack {
                HStack {
                    if store.settings.controlsSide == .right { Spacer() }
                    Button {
                        hubPresented = true
                    } label: {
                        Image(systemName: "square.grid.2x2")
                            .font(.system(size: 13, weight: .bold))
                            .foregroundColor(.white)
                            .frame(width: 34, height: 34)
                            .background(BTTheme.brandGradient.opacity(0.85))
                            .clipShape(Circle())
                    }
                    .padding(.horizontal, 12)
                    .padding(.top, max(8, geo.safeAreaInsets.top > 0 ? 2 : 8))
                    if store.settings.controlsSide == .left { Spacer() }
                }
                Spacer()
            }

        case .sideRail:
            HStack {
                if store.settings.controlsSide == .right { Spacer() }
                actionRail(compact: false)
                    .padding(.horizontal, 10)
                    .offset(y: railDragY * 0.35)
                    .gesture(
                        DragGesture(minimumDistance: 16)
                            .onChanged { railDragY = $0.translation.height }
                            .onEnded { val in
                                let dy = val.translation.height
                                withAnimation(.spring(response: 0.25, dampingFraction: 0.8)) { railDragY = 0 }
                                if abs(dy) > 48 {
                                    let next = store.settings.swipeDownForNext ? (dy > 0 ? 1 : -1) : (dy < 0 ? 1 : -1)
                                    navigate(offset: next)
                                }
                            }
                    )
                if store.settings.controlsSide == .left { Spacer() }
            }

        case .bubble:
            if controlsExpanded {
                VStack {
                    HStack {
                        if onRight { Spacer() }
                        actionRail(compact: true)
                            .padding(.horizontal, margin)
                            .padding(.top, max(geo.safeAreaInsets.top + 38, min(baseY - 40, geo.size.height - geo.safeAreaInsets.bottom - 380)))
                        if !onRight { Spacer() }
                    }
                    Spacer()
                }
                .transition(.scale(scale: 0.88, anchor: onRight ? .topTrailing : .topLeading).combined(with: .opacity))
            } else {
                // Collapsible draggable B bubble
                let xPos = onRight ? (geo.size.width - 34) : 34
                bubbleHandle
                    .position(
                        x: xPos + bubbleDragOffset.width,
                        y: baseY + bubbleDragOffset.height
                    )
                    .gesture(
                        DragGesture(minimumDistance: 6)
                            .onChanged { val in
                                isDraggingBubble = true
                                bubbleDragOffset = val.translation
                            }
                            .onEnded { val in
                                let finalX = xPos + val.translation.width
                                let finalY = baseY + val.translation.height
                                let snapRight = finalX >= geo.size.width / 2
                                let clampedY = max(geo.safeAreaInsets.top + 54, min(geo.size.height - geo.safeAreaInsets.bottom - 80, finalY))
                                withAnimation(.spring(response: 0.28, dampingFraction: 0.82)) {
                                    store.settings.bubbleRightEdge = snapRight
                                    store.settings.bubbleYFraction = Double(clampedY / max(1, geo.size.height))
                                    bubbleDragOffset = .zero
                                    isDraggingBubble = false
                                }
                                store.saveSettings()
                            }
                    )
            }
        }
    }

    private var bubbleHandle: some View {
        ZStack {
            Circle()
                .fill(BTTheme.brandGradient)
                .frame(width: 48, height: 48)
                .shadow(color: BTTheme.indigo.opacity(0.45), radius: 10, y: 4)
            Circle()
                .stroke(Color.white.opacity(0.45), lineWidth: 1.5)
                .frame(width: 48, height: 48)
            Text("B")
                .font(.system(size: 20, weight: .black, design: .rounded))
                .foregroundColor(.white)
        }
        .scaleEffect(isDraggingBubble ? 1.08 : 1.0)
        .onTapGesture {
            haptic(.light)
            withAnimation(.spring(response: 0.25, dampingFraction: 0.82)) {
                controlsExpanded = true
            }
            scheduleCollapse()
        }
    }

    private func actionRail(compact: Bool) -> some View {
        VStack(spacing: compact ? 8 : 10) {
            if compact {
                railButton(icon: "xmark", label: "Hide", tint: BTTheme.textSecondary) {
                    withAnimation(.spring(response: 0.22, dampingFraction: 0.85)) { controlsExpanded = false }
                    cancelCollapse()
                }
            }

            railButton(icon: "chevron.up", label: "Prev") {
                navigate(offset: -1)
                scheduleCollapse()
            }

            railButton(icon: "chevron.down", label: "Next", primary: true) {
                navigate(offset: 1)
                scheduleCollapse()
            }

            if isRssDeck {
                railButton(
                    icon: showingReaderCard ? "safari" : "book",
                    label: showingReaderCard ? "Web" : "Read",
                    tint: BTTheme.cyan
                ) {
                    showLiveWeb.toggle()
                    haptic(.light)
                    triggerFlash(showLiveWeb ? "Live Web" : "Reader Mode")
                    scheduleCollapse()
                }
            }

            railButton(
                icon: store.isDone(currentDoneId) ? "checkmark.circle.fill" : "checkmark.circle",
                label: store.isDone(currentDoneId) ? "Done" : "Read",
                tint: store.isDone(currentDoneId) ? BTTheme.emerald : BTTheme.textPrimary
            ) {
                let done = store.toggleDone(currentDoneId)
                haptic(.medium)
                triggerFlash(done ? "Marked done" : "Cleared")
                scheduleCollapse()
            }

            railButton(
                icon: store.isBookmarked(activeUrl) ? "bookmark.fill" : "bookmark",
                label: "Save",
                tint: store.isBookmarked(activeUrl) ? BTTheme.indigo : BTTheme.textPrimary
            ) {
                guard !activeUrl.isEmpty else { return }
                let saved = store.toggleBookmark(title: activeTitle, url: activeUrl, source: activeSourceLabel)
                haptic(.light)
                triggerFlash(saved ? "Saved" : "Unsaved")
                scheduleCollapse()
            }

            railButton(icon: "square.grid.2x2.fill", label: "Hub") {
                controlsExpanded = false
                cancelCollapse()
                hubPresented = true
            }
        }
        .padding(.vertical, 10)
        .padding(.horizontal, 7)
        .background(Color(hex: 0x0C0F14, opacity: 0.90))
        .overlay(
            RoundedRectangle(cornerRadius: 24, style: .continuous)
                .stroke(BTTheme.border, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
        .shadow(color: Color.black.opacity(0.45), radius: 14, y: 6)
    }

    private func railButton(icon: String, label: String, primary: Bool = false, tint: Color = BTTheme.textPrimary, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 2) {
                Image(systemName: icon)
                    .font(.system(size: 16, weight: .semibold))
                Text(label)
                    .font(.system(size: 9.5, weight: .semibold))
            }
            .foregroundColor(primary ? .white : tint)
            .frame(width: 44, height: 42)
            .background(
                Group {
                    if primary {
                        RoundedRectangle(cornerRadius: 14, style: .continuous).fill(BTTheme.brandGradient)
                    } else {
                        RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color.white.opacity(0.08))
                    }
                }
            )
        }
    }

    // MARK: - Actions

    private func configureWebManager() {
        let storeRef = store
        webManager.useDesktopUA = { [weak storeRef] in
            storeRef?.settings.desktopUserAgent ?? false
        }
        webManager.onTitleUrl = { [weak storeRef] key, title, url in
            guard let storeRef = storeRef else { return }
            if key == "adhoc" && !title.isEmpty {
                adHocTitle = title
            }
            if !url.isEmpty {
                storeRef.recordHistory(title: title.isEmpty ? url : title, url: url, source: storeRef.activeDeck.title)
            }
        }
    }

    private func loadActiveDeck() {
        let deck = activeDeck
        if deck.kind == .rss {
            Task {
                let cached = await rssRepo.loadCached(deckId: deck.id)
                if !cached.isEmpty && activeDeck.id == deck.id {
                    articles = cached
                }
                await fetchRss(deck: deck, force: cached.isEmpty)
            }
        } else {
            articles = []
            preloadNeighbors()
            triggerFlash(activeTitle)
        }
    }

    private func fetchRss(deck: Deck, force: Bool) async {
        if force || articles.isEmpty { isFetchingFeed = true }
        let fetched = await rssRepo.fetchDeck(deck)
        if activeDeck.id == deck.id {
            if !fetched.isEmpty {
                articles = fetched
                if currentIndex >= articles.count { currentIndex = 0 }
                if let art = currentArticle {
                    triggerFlash("\(deck.title) · \(art.sourceTitle)")
                }
            }
            isFetchingFeed = false
        }
    }

    private func openAdHoc(url: String, title: String) {
        adHocUrl = url
        adHocTitle = title
        showLiveWeb = true
        animTrigger += 1
        triggerFlash(title)
    }

    private func navigate(offset: Int) {
        guard adHocUrl == nil else {
            adHocUrl = nil
            showLiveWeb = activeDeck.kind != .rss
            animTrigger += 1
            triggerFlash(activeTitle)
            return
        }
        let total = itemCount
        guard total > 0 else { return }

        var nextIdx = safeIndex(currentIndex + offset, count: total)
        if store.settings.skipReadItems && total > 1 {
            for _ in 0..<total {
                let candidateId = isRssDeck ? "art:\(articles[nextIdx].id)" : "src:\(activeDeck.sources[nextIdx].id)"
                if !store.isDone(candidateId) { break }
                nextIdx = safeIndex(nextIdx + (offset >= 0 ? 1 : -1), count: total)
            }
        }

        lastOffset = offset
        withAnimation(.easeOut(duration: 0.22)) {
            currentIndex = nextIdx
        }
        animTrigger += 1
        showLiveWeb = activeDeck.kind != .rss
        haptic(.light)
        triggerFlash("\(safeIndex(currentIndex, count: total) + 1)/\(total)  ·  \(activeTitle)")

        if !isRssDeck { preloadNeighbors() }
    }

    private func preloadNeighbors() {
        guard store.settings.preloadNext, !isRssDeck, activeDeck.sources.count > 1 else { return }
        let nextIdx = safeIndex(currentIndex + 1, count: activeDeck.sources.count)
        let s = activeDeck.sources[nextIdx]
        webManager.preload(key: "src:\(s.id)", url: s.url)
    }

    private func safeIndex(_ idx: Int, count: Int) -> Int {
        guard count > 0 else { return 0 }
        let m = idx % count
        return m >= 0 ? m : m + count
    }

    private func triggerFlash(_ text: String) {
        flashTask?.cancel()
        withAnimation(.easeOut(duration: 0.16)) { flashText = text }
        flashTask = Task {
            try? await Task.sleep(nanoseconds: 1_900_000_000)
            guard !Task.isCancelled else { return }
            await MainActor.run {
                withAnimation(.easeIn(duration: 0.22)) { flashText = nil }
            }
        }
    }

    private func scheduleCollapse() {
        collapseTask?.cancel()
        guard store.settings.controlsMode == .bubble && store.settings.autoCollapseControls else { return }
        collapseTask = Task {
            try? await Task.sleep(nanoseconds: 3_600_000_000)
            guard !Task.isCancelled else { return }
            await MainActor.run {
                withAnimation(.spring(response: 0.25, dampingFraction: 0.85)) {
                    controlsExpanded = false
                }
            }
        }
    }

    private func cancelCollapse() {
        collapseTask?.cancel()
    }

    private func haptic(_ style: UIImpactFeedbackGenerator.FeedbackStyle) {
        guard store.settings.hapticsEnabled else { return }
        UIImpactFeedbackGenerator(style: style).impactOccurred()
    }
}

struct ShareItem: Identifiable {
    let id = UUID()
    let text: String
}

struct ActivityShareSheet: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }
    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}
