import SwiftUI
import UIKit

/**
 * 4-tab BrowserToc Hub sheet: Decks | Sources | Saved | Settings.
 * Includes URL/search bar (DuckDuckGo fallback), deck creation, JSON/OPML import & export,
 * bookmarks/history/logins management, and reader theme controls.
 */
struct HubSheet: View {
    @EnvironmentObject private var store: DeckStore
    @Environment(\.dismiss) private var dismiss

    let activeDeck: Deck
    let activeTitle: String
    let activeUrl: String
    let activeSourceLabel: String
    let articles: [FeedArticle]
    let isFetchingFeed: Bool
    let showingLiveWeb: Bool

    let onSelectDeck: (String) -> Void
    let onSelectArticle: (Int) -> Void
    let onSelectSource: (Int) -> Void
    let onOpenAdHoc: (String, String) -> Void
    let onRefreshDeck: () -> Void
    let onReloadDomain: (String) -> Void
    let onApplyUaAll: () -> Void
    let onShareText: (String) -> Void

    enum Tab: String, CaseIterable { case decks = "Decks", sources = "Sources", saved = "Saved", settings = "Settings" }
    enum SavedSubTab: String, CaseIterable { case bookmarks = "Bookmarks", history = "History", logins = "Logins" }

    @State private var tab: Tab = .decks
    @State private var savedSubTab: SavedSubTab = .bookmarks
    @State private var addressText: String = ""
    @State private var searchText: String = ""

    @State private var showNewDeckAlert: Bool = false
    @State private var newDeckTitle: String = ""
    @State private var newDeckKind: DeckKind = .rss

    @State private var showAddSourceAlert: Bool = false
    @State private var newSourceTitle: String = ""
    @State private var newSourceUrl: String = ""

    @State private var showImportSheet: Bool = false
    @State private var importText: String = ""
    @State private var importMessage: String? = nil

    @State private var accounts: [SiteAccount] = []
    @State private var loadingAccounts: Bool = false

    var body: some View {
        NavigationStack {
            ZStack {
                BTTheme.bg.ignoresSafeArea()

                VStack(spacing: 12) {
                    // Header brand + streak
                    HStack(spacing: 10) {
                        ZStack {
                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                .fill(BTTheme.brandGradient)
                                .frame(width: 34, height: 34)
                            Text("B")
                                .font(.system(size: 18, weight: .black, design: .rounded))
                                .foregroundColor(.white)
                        }
                        VStack(alignment: .leading, spacing: 1) {
                            Text("BrowserToc")
                                .font(.system(size: 17, weight: .bold))
                                .foregroundColor(BTTheme.textPrimary)
                            Text("\(activeDeck.title) · \(activeDeck.kind.label)")
                                .font(.system(size: 12))
                                .foregroundColor(BTTheme.textSecondary)
                        }
                        Spacer()
                        HStack(spacing: 4) {
                            Image(systemName: "flame.fill")
                                .font(.system(size: 11))
                                .foregroundColor(BTTheme.cyan)
                            Text("\(store.streak)")
                                .font(.system(size: 12, weight: .bold))
                                .foregroundColor(BTTheme.textPrimary)
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(BTTheme.surfaceElevated)
                        .clipShape(Capsule())

                        Button { dismiss() } label: {
                            Image(systemName: "xmark.circle.fill")
                                .font(.system(size: 22))
                                .foregroundColor(BTTheme.textMuted)
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 14)

                    // Real editable URL / search bar
                    HStack(spacing: 8) {
                        Image(systemName: "magnifyingglass")
                            .font(.system(size: 14))
                            .foregroundColor(BTTheme.textMuted)
                        TextField("Enter URL or search DuckDuckGo…", text: $addressText)
                            .font(.system(size: 14))
                            .foregroundColor(BTTheme.textPrimary)
                            .autocapitalization(.none)
                            .disableAutocorrection(true)
                            .keyboardType(.URL)
                            .submitLabel(.go)
                            .onSubmit { submitAddress() }
                        if !addressText.isEmpty {
                            Button { addressText = "" } label: {
                                Image(systemName: "xmark.circle.fill")
                                    .foregroundColor(BTTheme.textMuted)
                            }
                        }
                        Button("Go") { submitAddress() }
                            .font(.system(size: 13, weight: .bold))
                            .foregroundColor(.white)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 6)
                            .background(BTTheme.brandGradient)
                            .clipShape(Capsule())
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(BTTheme.surface)
                    .overlay(RoundedRectangle(cornerRadius: 14).stroke(BTTheme.borderSubtle, lineWidth: 1))
                    .clipShape(RoundedRectangle(cornerRadius: 14))
                    .padding(.horizontal, 16)

                    // Quick action strip
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            quickAction(icon: "arrow.clockwise", label: "Refresh") {
                                onRefreshDeck()
                                dismiss()
                            }
                            quickAction(icon: "square.and.arrow.up", label: "Share Deck") {
                                onShareText(store.exportDeckJson(activeDeck))
                            }
                            if !activeUrl.isEmpty, let u = URL(string: activeUrl) {
                                Link(destination: u) {
                                    HStack(spacing: 5) {
                                        Image(systemName: "safari")
                                        Text("Safari")
                                    }
                                    .font(.system(size: 12, weight: .semibold))
                                    .foregroundColor(BTTheme.textPrimary)
                                    .padding(.horizontal, 12)
                                    .padding(.vertical, 7)
                                    .background(BTTheme.surfaceElevated)
                                    .clipShape(Capsule())
                                }
                            }
                            quickAction(icon: "plus.square.on.square", label: "New Deck") {
                                newDeckTitle = ""
                                newDeckKind = .rss
                                showNewDeckAlert = true
                            }
                            quickAction(icon: "tray.and.arrow.down", label: "Import") {
                                importText = ""
                                importMessage = nil
                                showImportSheet = true
                            }
                        }
                        .padding(.horizontal, 16)
                    }

                    // Primary 4-tab switcher
                    Picker("Section", selection: $tab) {
                        ForEach(Tab.allCases, id: \.self) { t in
                            Text(t.rawValue).tag(t)
                        }
                    }
                    .pickerStyle(.segmented)
                    .padding(.horizontal, 16)

                    // Tab body
                    Group {
                        switch tab {
                        case .decks: decksTab
                        case .sources: sourcesTab
                        case .saved: savedTab
                        case .settings: settingsTab
                        }
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            }
            .onChange(of: tab) { newTab in
                if newTab == .saved && savedSubTab == .logins {
                    refreshAccounts()
                }
            }
            .onChange(of: savedSubTab) { sub in
                if sub == .logins { refreshAccounts() }
            }
            .sheet(isPresented: $showNewDeckAlert) { newDeckSheet }
            .sheet(isPresented: $showAddSourceAlert) { addSourceSheet }
            .sheet(isPresented: $showImportSheet) { importDeckSheet }
        }
        .preferredColorScheme(.dark)
    }

    // MARK: - Decks Tab

    private var decksTab: some View {
        ScrollView {
            VStack(spacing: 10) {
                ForEach(store.decks) { deck in
                    let isSelected = deck.id == activeDeck.id
                    Button {
                        onSelectDeck(deck.id)
                    } label: {
                        HStack(spacing: 12) {
                            ZStack {
                                RoundedRectangle(cornerRadius: 10, style: .continuous)
                                    .fill(isSelected ? BTTheme.brandGradient : LinearGradient(colors: [BTTheme.surfaceElevated, BTTheme.surfaceElevated], startPoint: .top, endPoint: .bottom))
                                    .frame(width: 40, height: 40)
                                Text(deck.kind.badge)
                                    .font(.system(size: 16, weight: .black, design: .rounded))
                                    .foregroundColor(.white)
                            }
                            VStack(alignment: .leading, spacing: 3) {
                                Text(deck.title)
                                    .font(.system(size: 15, weight: .semibold))
                                    .foregroundColor(BTTheme.textPrimary)
                                Text("\(deck.kind.label) · \(deck.sources.count) sources · \(deck.category)")
                                    .font(.system(size: 12))
                                    .foregroundColor(BTTheme.textSecondary)
                            }
                            Spacer()
                            if isSelected {
                                Image(systemName: "checkmark.circle.fill")
                                    .foregroundColor(BTTheme.cyan)
                            }
                        }
                        .padding(12)
                        .background(BTTheme.surface)
                        .overlay(
                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                .stroke(isSelected ? BTTheme.cyan.opacity(0.65) : BTTheme.borderSubtle, lineWidth: 1)
                        )
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    .contextMenu {
                        Button {
                            onShareText(store.exportDeckJson(deck))
                        } label: { Label("Share Deck JSON", systemImage: "square.and.arrow.up") }

                        if store.decks.count > 1 {
                            Button(role: .destructive) {
                                _ = store.removeDeck(deck.id)
                            } label: { Label("Delete Deck", systemImage: "trash") }
                        }
                    }
                }
            }
            .padding(16)
        }
    }

    // MARK: - Sources Tab

    private var sourcesTab: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    TextField("Filter items or sources…", text: $searchText)
                        .font(.system(size: 13))
                        .foregroundColor(BTTheme.textPrimary)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 8)
                        .background(BTTheme.surface)
                        .clipShape(RoundedRectangle(cornerRadius: 10))
                    Button {
                        newSourceTitle = ""
                        newSourceUrl = ""
                        showAddSourceAlert = true
                    } label: {
                        Label("Add", systemImage: "plus")
                            .font(.system(size: 13, weight: .bold))
                            .foregroundColor(.white)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 8)
                            .background(BTTheme.brandGradient)
                            .clipShape(RoundedRectangle(cornerRadius: 10))
                    }
                }

                if activeDeck.kind == .rss && !articles.isEmpty {
                    Text("LATEST STORIES (\(articles.count))")
                        .font(.system(size: 11, weight: .bold))
                        .foregroundColor(BTTheme.textMuted)
                    let q = searchText.lowercased().trimmingCharacters(in: .whitespaces)
                    ForEach(Array(articles.enumerated()), id: \.element.id) { idx, art in
                        if q.isEmpty || art.title.lowercased().contains(q) || art.sourceTitle.lowercased().contains(q) {
                            Button { onSelectArticle(idx) } label: {
                                HStack(alignment: .top, spacing: 10) {
                                    VStack(alignment: .leading, spacing: 3) {
                                        Text(art.title)
                                            .font(.system(size: 14, weight: .semibold))
                                            .foregroundColor(BTTheme.textPrimary)
                                            .lineLimit(2)
                                            .multilineTextAlignment(.leading)
                                        Text("\(art.sourceTitle) · \(art.readMinutes) min")
                                            .font(.system(size: 11))
                                            .foregroundColor(BTTheme.textSecondary)
                                    }
                                    Spacer()
                                    if store.isDone("art:\(art.id)") {
                                        Image(systemName: "checkmark.circle.fill")
                                            .foregroundColor(BTTheme.emerald)
                                    }
                                }
                                .padding(10)
                                .background(BTTheme.surface)
                                .clipShape(RoundedRectangle(cornerRadius: 12))
                            }
                        }
                    }
                }

                Text("DECK SOURCES (\(activeDeck.sources.count))")
                    .font(.system(size: 11, weight: .bold))
                    .foregroundColor(BTTheme.textMuted)
                    .padding(.top, 6)

                ForEach(Array(activeDeck.sources.enumerated()), id: \.element.id) { idx, src in
                    HStack(spacing: 10) {
                        Button {
                            if activeDeck.kind == .rss {
                                onOpenAdHoc(src.url, src.title)
                            } else {
                                onSelectSource(idx)
                            }
                        } label: {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(src.title)
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundColor(BTTheme.textPrimary)
                                Text(src.url)
                                    .font(.system(size: 11))
                                    .foregroundColor(BTTheme.textMuted)
                                    .lineLimit(1)
                            }
                            Spacer()
                        }
                        Button(role: .destructive) {
                            store.removeSource(deckId: activeDeck.id, sourceId: src.id)
                        } label: {
                            Image(systemName: "minus.circle")
                                .foregroundColor(BTTheme.danger.opacity(0.85))
                        }
                    }
                    .padding(10)
                    .background(BTTheme.surface)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                }
            }
            .padding(16)
        }
    }

    // MARK: - Saved Tab

    private var savedTab: some View {
        VStack(spacing: 10) {
            Picker("Saved", selection: $savedSubTab) {
                ForEach(SavedSubTab.allCases, id: \.self) { s in Text(s.rawValue).tag(s) }
            }
            .pickerStyle(.segmented)
            .padding(.horizontal, 16)

            ScrollView {
                VStack(spacing: 8) {
                    switch savedSubTab {
                    case .bookmarks:
                        if store.bookmarks.isEmpty {
                            emptyRow("No saved bookmarks yet")
                        } else {
                            ForEach(store.bookmarks) { item in
                                savedRow(item, showDelete: true)
                            }
                        }
                    case .history:
                        if store.history.isEmpty {
                            emptyRow("No browsing history yet")
                        } else {
                            ForEach(store.history) { item in
                                savedRow(item, showDelete: false)
                            }
                        }
                    case .logins:
                        if loadingAccounts {
                            ProgressView().tint(BTTheme.cyan).padding(.top, 24)
                        } else if accounts.isEmpty {
                            emptyRow("Web game domains will appear here for cookie management.")
                        } else {
                            ForEach(accounts) { acc in
                                HStack(spacing: 10) {
                                    Circle()
                                        .fill(acc.hasCookies ? BTTheme.emerald : BTTheme.textMuted.opacity(0.5))
                                        .frame(width: 9, height: 9)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(acc.name)
                                            .font(.system(size: 14, weight: .semibold))
                                            .foregroundColor(BTTheme.textPrimary)
                                        Text("\(acc.domain) · \(acc.hasCookies ? "Session saved" : "No cookies")")
                                            .font(.system(size: 11))
                                            .foregroundColor(BTTheme.textSecondary)
                                    }
                                    Spacer()
                                    if acc.hasCookies {
                                        Button("Clear") {
                                            Task {
                                                await SiteAccounts.clearCookies(for: acc.domain)
                                                onReloadDomain(acc.domain)
                                                refreshAccounts()
                                            }
                                        }
                                        .font(.system(size: 12, weight: .semibold))
                                        .foregroundColor(BTTheme.danger)
                                    } else {
                                        Button("Open") {
                                            onOpenAdHoc(acc.loginUrl, acc.name)
                                        }
                                        .font(.system(size: 12, weight: .semibold))
                                        .foregroundColor(BTTheme.cyan)
                                    }
                                }
                                .padding(12)
                                .background(BTTheme.surface)
                                .clipShape(RoundedRectangle(cornerRadius: 12))
                            }
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 24)
            }
        }
    }

    private func savedRow(_ item: SavedEntry, showDelete: Bool) -> some View {
        HStack(spacing: 10) {
            Button { onOpenAdHoc(item.url, item.title) } label: {
                VStack(alignment: .leading, spacing: 2) {
                    Text(item.title)
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundColor(BTTheme.textPrimary)
                        .lineLimit(1)
                    Text("\(item.source) · \(item.url)")
                        .font(.system(size: 11))
                        .foregroundColor(BTTheme.textSecondary)
                        .lineLimit(1)
                }
                Spacer()
            }
            if showDelete {
                Button {
                    _ = store.toggleBookmark(title: item.title, url: item.url, source: item.source)
                } label: {
                    Image(systemName: "bookmark.slash")
                        .foregroundColor(BTTheme.textMuted)
                }
            }
        }
        .padding(12)
        .background(BTTheme.surface)
        .clipShape(RoundedRectangle(cornerRadius: 12))
    }

    // MARK: - Settings Tab

    private var settingsTab: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                sectionCard("Reader Appearance") {
                    VStack(alignment: .leading, spacing: 10) {
                        Text("Theme").font(.system(size: 12)).foregroundColor(BTTheme.textSecondary)
                        Picker("Theme", selection: $store.settings.readerTheme) {
                            ForEach(ReaderTheme.allCases, id: \.self) { t in Text(t.displayName).tag(t) }
                        }
                        .pickerStyle(.segmented)
                        .onChange(of: store.settings.readerTheme) { _ in store.saveSettings() }

                        Text("Text Size").font(.system(size: 12)).foregroundColor(BTTheme.textSecondary)
                        Picker("Size", selection: $store.settings.readerFontSize) {
                            Text("Small").tag(ReaderFontSize.small)
                            Text("Medium").tag(ReaderFontSize.medium)
                            Text("Large").tag(ReaderFontSize.large)
                        }
                        .pickerStyle(.segmented)
                        .onChange(of: store.settings.readerFontSize) { _ in store.saveSettings() }
                    }
                }

                sectionCard("Controls & Gestures") {
                    VStack(spacing: 10) {
                        Picker("Mode", selection: $store.settings.controlsMode) {
                            ForEach(ControlsMode.allCases, id: \.self) { m in Text(m.displayName).tag(m) }
                        }
                        .pickerStyle(.segmented)
                        .onChange(of: store.settings.controlsMode) { _ in store.saveSettings() }

                        Picker("Side", selection: $store.settings.controlsSide) {
                            Text("Right").tag(ControlsSide.right)
                            Text("Left").tag(ControlsSide.left)
                        }
                        .pickerStyle(.segmented)
                        .onChange(of: store.settings.controlsSide) { _ in store.saveSettings() }

                        Toggle("Auto-collapse bubble", isOn: $store.settings.autoCollapseControls)
                            .onChange(of: store.settings.autoCollapseControls) { _ in store.saveSettings() }
                        Toggle("Swipe down for next", isOn: $store.settings.swipeDownForNext)
                            .onChange(of: store.settings.swipeDownForNext) { _ in store.saveSettings() }
                        Toggle("2-finger swipe anywhere", isOn: $store.settings.twoFingerSwipe)
                            .onChange(of: store.settings.twoFingerSwipe) { _ in store.saveSettings() }
                    }
                    .font(.system(size: 14))
                    .foregroundColor(BTTheme.textPrimary)
                    .tint(BTTheme.cyan)
                }

                sectionCard("Reading & Browser") {
                    VStack(spacing: 10) {
                        Toggle("Skip items already read", isOn: $store.settings.skipReadItems)
                            .onChange(of: store.settings.skipReadItems) { _ in store.saveSettings() }
                        Toggle("Preload next web card", isOn: $store.settings.preloadNext)
                            .onChange(of: store.settings.preloadNext) { _ in store.saveSettings() }
                        Toggle("Haptic feedback", isOn: $store.settings.hapticsEnabled)
                            .onChange(of: store.settings.hapticsEnabled) { _ in store.saveSettings() }
                        Toggle("Request desktop sites", isOn: $store.settings.desktopUserAgent)
                            .onChange(of: store.settings.desktopUserAgent) { _ in
                                store.saveSettings()
                                onApplyUaAll()
                            }
                    }
                    .font(.system(size: 14))
                    .foregroundColor(BTTheme.textPrimary)
                    .tint(BTTheme.cyan)
                }

                Button {
                    store.restoreDefaults()
                    dismiss()
                } label: {
                    Text("Restore Starter Decks")
                        .font(.system(size: 14, weight: .semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 12)
                        .background(BTTheme.surfaceElevated)
                        .foregroundColor(BTTheme.textPrimary)
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                }
            }
            .padding(16)
        }
    }

    // MARK: - Sub-sheets

    private var newDeckSheet: some View {
        NavigationStack {
            Form {
                TextField("Deck title", text: $newDeckTitle)
                Picker("Deck type", selection: $newDeckKind) {
                    Text("RSS Reader").tag(DeckKind.rss)
                    Text("Web Games").tag(DeckKind.games)
                    Text("Web Deck").tag(DeckKind.web)
                }
            }
            .navigationTitle("New Deck")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { showNewDeckAlert = false } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Create") {
                        _ = store.createDeck(title: newDeckTitle, kind: newDeckKind)
                        showNewDeckAlert = false
                    }
                }
            }
        }
        .preferredColorScheme(.dark)
    }

    private var addSourceSheet: some View {
        NavigationStack {
            Form {
                TextField("Title (optional)", text: $newSourceTitle)
                TextField(activeDeck.kind == .rss ? "RSS / Atom / JSON Feed URL" : "Website or game URL", text: $newSourceUrl)
                    .autocapitalization(.none)
                    .disableAutocorrection(true)
                    .keyboardType(.URL)
            }
            .navigationTitle("Add to \(activeDeck.title)")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { showAddSourceAlert = false } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Add") {
                        if store.addSource(deckId: activeDeck.id, title: newSourceTitle, rawUrl: newSourceUrl) != nil {
                            showAddSourceAlert = false
                            onRefreshDeck()
                        }
                    }
                }
            }
        }
        .preferredColorScheme(.dark)
    }

    private var importDeckSheet: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 12) {
                Text("Paste a `browsertoc-deck-v1` JSON deck or an OPML RSS subscription file.")
                    .font(.system(size: 13))
                    .foregroundColor(BTTheme.textSecondary)
                TextEditor(text: $importText)
                    .font(.system(size: 12, design: .monospaced))
                    .frame(maxHeight: .infinity)
                    .padding(6)
                    .background(BTTheme.surface)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                if let msg = importMessage {
                    Text(msg).font(.system(size: 12)).foregroundColor(BTTheme.danger)
                }
            }
            .padding(16)
            .background(BTTheme.bg.ignoresSafeArea())
            .navigationTitle("Import Deck")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { showImportSheet = false } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Import") {
                        let raw = importText.trimmingCharacters(in: .whitespacesAndNewlines)
                        let deck: Deck? = raw.hasPrefix("{") ? store.importDeckJson(raw) : store.importOpml(raw)
                        if deck != nil {
                            showImportSheet = false
                            dismiss()
                        } else {
                            importMessage = "Could not parse deck JSON or OPML."
                        }
                    }
                }
            }
        }
        .preferredColorScheme(.dark)
    }

    // MARK: - Helpers

    private func submitAddress() {
        let trimmed = addressText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        if !trimmed.contains(" "), trimmed.contains("."), let clean = DeckStore.normalizeUrl(trimmed) {
            onOpenAdHoc(clean, SiteAccounts.extractHost(clean) ?? clean)
        } else {
            let encoded = trimmed.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? trimmed
            onOpenAdHoc("https://duckduckgo.com/?q=\(encoded)", "Search: \(trimmed)")
        }
    }

    private func refreshAccounts() {
        loadingAccounts = true
        Task {
            let res = await SiteAccounts.loadAccounts(decks: store.decks)
            accounts = res
            loadingAccounts = false
        }
    }

    private func quickAction(icon: String, label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 5) {
                Image(systemName: icon)
                Text(label)
            }
            .font(.system(size: 12, weight: .semibold))
            .foregroundColor(BTTheme.textPrimary)
            .padding(.horizontal, 12)
            .padding(.vertical, 7)
            .background(BTTheme.surfaceElevated)
            .clipShape(Capsule())
        }
    }

    private func sectionCard<Content: View>(_ title: String, @ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(title.uppercased())
                .font(.system(size: 11, weight: .bold))
                .foregroundColor(BTTheme.textMuted)
            content()
        }
        .padding(14)
        .background(BTTheme.surface)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private func emptyRow(_ text: String) -> some View {
        Text(text)
            .font(.system(size: 13))
            .foregroundColor(BTTheme.textSecondary)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 28)
    }
}
