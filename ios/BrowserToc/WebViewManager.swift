import Foundation
import WebKit
import UIKit

/**
 * Clean, store-safe LRU WKWebView pool for BrowserToc.
 * Zero JavaScript injection — every webpage loads untouched with shared cookies.
 */
@MainActor
final class WebViewManager: NSObject, ObservableObject {
    @Published var currentProgress: Double = 0
    @Published var isLoading: Bool = false
    @Published var errorMessage: String? = nil

    var useDesktopUA: () -> Bool = { false }
    var onTitleUrl: ((_ key: String, _ title: String, _ url: String) -> Void)?

    private let processPool = WKProcessPool()
    private let maxCached = 8

    private final class Entry {
        let key: String
        var currentUrl: String
        let webView: WKWebView
        var progressObs: NSKeyValueObservation?
        var progress: Double = 0
        var isLoading: Bool = true
        var error: String?
        init(key: String, url: String, webView: WKWebView) {
            self.key = key; self.currentUrl = url; self.webView = webView
        }
    }

    private var entries: [String: Entry] = [:]
    private var lru: [String] = []
    private var activeKey: String?

    func webView(for key: String, url: String, makeActive: Bool) -> WKWebView {
        if let e = entries[key] {
            touch(key)
            if makeActive {
                activeKey = key
                currentProgress = e.progress
                isLoading = e.isLoading
                errorMessage = e.error
            }
            if e.currentUrl != url && key == "adhoc", let u = URL(string: url) {
                e.currentUrl = url
                e.webView.load(URLRequest(url: u))
            }
            return e.webView
        }

        evictIfNeeded()
        let wv = makeWebView()
        let e = Entry(key: key, url: url, webView: wv)
        e.progressObs = wv.observe(\.estimatedProgress, options: [.new]) { [weak self] view, _ in
            Task { @MainActor in
                guard let self = self, let entry = self.entries[key] else { return }
                entry.progress = view.estimatedProgress
                if self.activeKey == key { self.currentProgress = view.estimatedProgress }
            }
        }
        entries[key] = e
        touch(key)
        if let u = URL(string: url) { wv.load(URLRequest(url: u)) }
        if makeActive {
            activeKey = key; currentProgress = 0.1; isLoading = true; errorMessage = nil
        }
        return wv
    }

    func preload(key: String, url: String) {
        guard entries[key] == nil, entries.count < maxCached else { return }
        _ = webView(for: key, url: url, makeActive: false)
    }

    func reload(key: String) {
        guard let e = entries[key] else { return }
        e.error = nil; e.isLoading = true; e.progress = 0.1
        if activeKey == key { errorMessage = nil; isLoading = true; currentProgress = 0.1 }
        e.webView.reload()
    }

    func reloadDomain(_ domain: String) {
        for e in entries.values where SiteAccounts.matchesDomain(e.currentUrl, domain: domain) {
            e.webView.reload()
        }
    }

    func applyUaAll() {
        let desktop = useDesktopUA()
        for e in entries.values {
            e.webView.customUserAgent = desktop ? Self.desktopUA : nil
            e.webView.reload()
        }
    }

    private func touch(_ key: String) {
        lru.removeAll { $0 == key }; lru.append(key)
    }

    private func evictIfNeeded() {
        while entries.count >= maxCached, let oldest = lru.first {
            if oldest == activeKey, lru.count > 1 { lru.removeFirst(); lru.append(oldest); continue }
            if let e = entries.removeValue(forKey: oldest) {
                e.progressObs?.invalidate()
                e.webView.stopLoading()
                e.webView.removeFromSuperview()
            }
            lru.removeAll { $0 == oldest }
        }
    }

    private func makeWebView() -> WKWebView {
        let cfg = WKWebViewConfiguration()
        cfg.processPool = processPool
        cfg.websiteDataStore = .default()
        cfg.allowsInlineMediaPlayback = true
        let wv = WKWebView(frame: .zero, configuration: cfg)
        wv.navigationDelegate = self
        wv.uiDelegate = self
        wv.allowsBackForwardNavigationGestures = true
        wv.isOpaque = false
        wv.backgroundColor = UIColor(red: 0.047, green: 0.059, blue: 0.078, alpha: 1.0)
        wv.scrollView.bounces = false
        wv.customUserAgent = useDesktopUA() ? Self.desktopUA : nil
        return wv
    }

    private func keyFor(_ wv: WKWebView) -> String? { entries.first { $0.value.webView === wv }?.key }

    private static let desktopUA =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15"
}

extension WebViewManager: WKNavigationDelegate, WKUIDelegate {
    nonisolated func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
        Task { @MainActor in
            guard let k = self.keyFor(webView), let e = self.entries[k] else { return }
            e.isLoading = true; e.error = nil
            if self.activeKey == k { self.isLoading = true; self.errorMessage = nil }
        }
    }

    nonisolated func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        Task { @MainActor in
            guard let k = self.keyFor(webView), let e = self.entries[k] else { return }
            e.isLoading = false; e.progress = 1.0
            if let u = webView.url?.absoluteString { e.currentUrl = u }
            if self.activeKey == k { self.isLoading = false; self.currentProgress = 1.0 }
            self.onTitleUrl?(k, webView.title ?? "", e.currentUrl)
        }
    }

    nonisolated func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        if (error as NSError).code == NSURLErrorCancelled { return }
        Task { @MainActor in
            guard let k = self.keyFor(webView), let e = self.entries[k] else { return }
            e.isLoading = false; e.error = error.localizedDescription
            if self.activeKey == k { self.isLoading = false; self.errorMessage = error.localizedDescription }
        }
    }

    nonisolated func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration, for navigationAction: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        if navigationAction.targetFrame == nil, let url = navigationAction.request.url {
            if url.scheme == "http" || url.scheme == "https" { webView.load(navigationAction.request) }
        }
        return nil
    }
}
