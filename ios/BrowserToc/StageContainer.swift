import SwiftUI
import UIKit
import WebKit

/**
 * UIViewRepresentable hosting kept-alive WKWebViews inside a smooth vertical stage
 * with two-finger vertical swipe (never conflicts with pinch-zoom or game drags).
 */
struct StageContainer: UIViewRepresentable {
    let activeWebView: WKWebView
    let animationTrigger: Int
    let lastOffset: Int
    let swipeDownForNext: Bool
    let twoFingerSwipeEnabled: Bool
    let onNavigate: (Int) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(self)
    }

    func makeUIView(context: Context) -> StageHostView {
        let host = StageHostView()
        host.backgroundColor = UIColor(red: 0.047, green: 0.059, blue: 0.078, alpha: 1.0)
        host.clipsToBounds = true

        let twoFingerPan = UIPanGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.handleTwoFingerPan(_:)))
        twoFingerPan.minimumNumberOfTouches = 2
        twoFingerPan.maximumNumberOfTouches = 2
        twoFingerPan.delegate = context.coordinator
        host.addGestureRecognizer(twoFingerPan)
        context.coordinator.twoFingerPan = twoFingerPan

        context.coordinator.hostView = host
        host.attach(webView: activeWebView, animatedDirection: 0)
        context.coordinator.lastTrigger = animationTrigger
        return host
    }

    func updateUIView(_ uiView: StageHostView, context: Context) {
        context.coordinator.parent = self
        context.coordinator.twoFingerPan?.isEnabled = twoFingerSwipeEnabled

        if context.coordinator.lastTrigger != animationTrigger {
            context.coordinator.lastTrigger = animationTrigger
            let dir: CGFloat
            if lastOffset == 0 {
                dir = 0
            } else if swipeDownForNext {
                dir = lastOffset > 0 ? 1 : -1
            } else {
                dir = lastOffset > 0 ? -1 : 1
            }
            uiView.attach(webView: activeWebView, animatedDirection: dir)
        } else if uiView.currentWebView !== activeWebView {
            uiView.attach(webView: activeWebView, animatedDirection: 0)
        }
    }

    final class StageHostView: UIView {
        weak var currentWebView: WKWebView?

        func attach(webView: WKWebView, animatedDirection: CGFloat) {
            let previous = currentWebView
            guard previous !== webView else { return }

            webView.removeFromSuperview()
            webView.translatesAutoresizingMaskIntoConstraints = false
            addSubview(webView)
            NSLayoutConstraint.activate([
                webView.topAnchor.constraint(equalTo: topAnchor),
                webView.bottomAnchor.constraint(equalTo: bottomAnchor),
                webView.leadingAnchor.constraint(equalTo: leadingAnchor),
                webView.trailingAnchor.constraint(equalTo: trailingAnchor)
            ])
            currentWebView = webView

            if animatedDirection == 0 || previous == nil || bounds.height <= 0 {
                previous?.removeFromSuperview()
                webView.transform = .identity
                webView.alpha = 1
                return
            }

            let travel = bounds.height
            webView.transform = CGAffineTransform(translationX: 0, y: -animatedDirection * travel * 0.22).scaledBy(x: 0.96, y: 0.96)
            webView.alpha = 0.85
            if let prev = previous {
                bringSubviewToFront(prev)
            }

            UIView.animate(withDuration: 0.25, delay: 0, options: [.curveEaseOut]) {
                previous?.transform = CGAffineTransform(translationX: 0, y: animatedDirection * travel)
                webView.transform = .identity
                webView.alpha = 1
            } completion: { _ in
                previous?.transform = .identity
                previous?.removeFromSuperview()
            }
        }
    }

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        var parent: StageContainer
        weak var hostView: StageHostView?
        var twoFingerPan: UIPanGestureRecognizer?
        var lastTrigger: Int = 0

        init(_ parent: StageContainer) {
            self.parent = parent
        }

        func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer) -> Bool {
            true
        }

        func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
            guard let pan = gestureRecognizer as? UIPanGestureRecognizer, let host = hostView else { return false }
            let vel = pan.velocity(in: host)
            if pan === twoFingerPan {
                return abs(vel.y) > abs(vel.x) * 1.35 && abs(vel.y) > 40
            }
            return false
        }

        @objc func handleTwoFingerPan(_ pan: UIPanGestureRecognizer) {
            guard let host = hostView, let wv = host.currentWebView else { return }
            let dy = pan.translation(in: host).y
            let vy = pan.velocity(in: host).y

            switch pan.state {
            case .changed:
                wv.transform = CGAffineTransform(translationX: 0, y: dy * 0.65)
            case .ended, .cancelled:
                let threshold = max(65, host.bounds.height * 0.14)
                let commit = abs(dy) > threshold || abs(vy) > 650
                let matches = vy == 0 || dy == 0 || (vy * dy) > 0
                if commit && matches {
                    let sign = abs(dy) > 10 ? dy : vy
                    let offset: Int
                    if parent.swipeDownForNext {
                        offset = sign > 0 ? 1 : -1
                    } else {
                        offset = sign < 0 ? 1 : -1
                    }
                    UIView.animate(withDuration: 0.16, animations: {
                        wv.transform = CGAffineTransform(translationX: 0, y: (sign > 0 ? 1 : -1) * host.bounds.height)
                    }) { _ in
                        wv.transform = .identity
                        self.parent.onNavigate(offset)
                    }
                } else {
                    UIView.animate(withDuration: 0.2, delay: 0, usingSpringWithDamping: 0.85, initialSpringVelocity: 0.5) {
                        wv.transform = .identity
                    }
                }
            default:
                break
            }
        }
    }
}
