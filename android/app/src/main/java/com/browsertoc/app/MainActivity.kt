package com.browsertoc.app

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.browsertoc.app.data.ChessComRepository
import com.browsertoc.app.data.ChessDailyGame
import com.browsertoc.app.data.ControlsMode
import com.browsertoc.app.data.ControlsSide
import com.browsertoc.app.data.DeckKind
import com.browsertoc.app.data.DeckSource
import com.browsertoc.app.data.DeckStore
import com.browsertoc.app.data.FeedArticle
import com.browsertoc.app.data.RssRepository
import com.browsertoc.app.data.SiteAccounts
import com.browsertoc.app.data.StarterDecks
import com.browsertoc.app.databinding.ActivityMainBinding
import com.browsertoc.app.ui.HubBottomSheet
import com.browsertoc.app.ui.ReaderCardView
import com.browsertoc.app.ui.WebViewManager
import java.util.concurrent.Executors
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var store: DeckStore
    private lateinit var rssRepo: RssRepository
    private val chessRepo = ChessComRepository()
    private lateinit var webManager: WebViewManager
    private lateinit var readerView: ReaderCardView

    private val rssExecutor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private var autoCollapseRunnable: Runnable? = null

    private var articles: List<FeedArticle> = emptyList()
    private var activeItemIndex = 0
    private var liveWebOverride = false
    private var adHocUrl: String? = null
    private var injectedSource: DeckSource? = null
    private var injectedLabel: String? = null
    private var lastSwipeWasInjected = false
    private var endlessCursor = 0
    private var controlsExpanded = false
    private var safeTop = 0
    private var safeBottom = 0

    private val onboardingLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        store.reload()
        applySettingsToUi()
        if (res.resultCode == RESULT_OK) {
            loadActiveDeck(forceRefresh = true)
            refreshChessDailyGames(force = true)
        }
    }

    private val settingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val data = res.data
        store.reload()
        applySettingsToUi()
        if (data?.getBooleanExtra(SettingsActivity.EXTRA_UA_CHANGED, false) == true) {
            webManager.applyUaAll()
        }
        if (data?.getBooleanExtra(SettingsActivity.EXTRA_DECK_CHANGED, false) == true) {
            loadActiveDeck(forceRefresh = true)
        }
        val updatedDomains = data?.getStringArrayListExtra(SettingsActivity.EXTRA_UPDATED_DOMAINS)
        if (!updatedDomains.isNullOrEmpty()) {
            updatedDomains.forEach { webManager.reloadDomain(it) }
        }
        val openUrl = data?.getStringExtra(SettingsActivity.EXTRA_OPEN_URL)
        if (!openUrl.isNullOrBlank()) {
            injectedSource = null
            injectedLabel = null
            adHocUrl = openUrl
            showCurrentItem(0)
        }
        refreshChessDailyGames(force = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        store = DeckStore(this)
        rssRepo = RssRepository(this)
        readerView = ReaderCardView(this).apply {
            onOpenLiveWeb = { a ->
                liveWebOverride = true
                showCurrentItem(animatedOffset = 0)
            }
            onToggleBookmark = { a ->
                val saved = store.toggleBookmark(a.title, a.link, a.sourceTitle)
                bindReader(a)
                Toast.makeText(this@MainActivity, if (saved) "Saved!" else "Removed bookmark", Toast.LENGTH_SHORT).show()
            }
            onToggleDone = { a ->
                store.toggleDone(a.id)
                bindReader(a)
                updateUiLabels()
            }
            onNextArticle = { navigateBy(1) }
            onShare = { a ->
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "${a.title} — ${a.link}")
                }, "Share"))
            }
        }

        webManager = WebViewManager(
            context = this,
            useDesktopUa = { store.settings.desktopUserAgent },
            onProgress = { key, p ->
                runOnUiThread {
                    if (key == activeWebKey()) updateProgress(p)
                }
            },
            onState = { key, loading, err ->
                runOnUiThread {
                    if (key == activeWebKey()) updateError(loading, err)
                }
            },
            onUrlTitle = { key, title, url ->
                runOnUiThread {
                    if (key == activeWebKey()) {
                        store.recordHistory(title, url, store.activeDeck.title)
                    }
                    if (SiteAccounts.matchesDomain(url, "chess.com")) {
                        refreshChessDailyGames(force = true)
                    }
                }
            }
        )

        setupInsets()
        setupStage()
        setupBubble()
        setupControls()
        setupBack()

        applySettingsToUi()
        loadActiveDeck(forceRefresh = true)
        refreshChessDailyGames(force = false)
        binding.rootLayout.post {
            positionBubble(animate = false)
            updateRestControls()
        }
        if (!store.settings.onboardingCompleted) {
            onboardingLauncher.launch(Intent(this, OnboardingActivity::class.java))
        } else {
            maybeShowHint()
        }
    }

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootLayout) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            safeTop = sys.top
            safeBottom = maxOf(sys.bottom, ime.bottom)
            binding.stageView.setPadding(sys.left, sys.top, sys.right, safeBottom)
            binding.loadProgress.translationY = sys.top.toFloat()
            binding.topGrabHandle.translationY = sys.top.toFloat()
            applyLayout()
            positionBubble(animate = false)
            insets
        }
    }

    private fun useRightSide(): Boolean = when (store.settings.controlsMode) {
        ControlsMode.BUBBLE -> store.settings.bubbleRightEdge
        else -> store.settings.controlsSide == ControlsSide.RIGHT
    }

    private fun applyLayout() {
        val railLp = binding.sideRail.layoutParams as FrameLayout.LayoutParams
        val pillLp = binding.topInfoPill.layoutParams as FrameLayout.LayoutParams
        val wakeLp = binding.railWakeTab.layoutParams as FrameLayout.LayoutParams
        if (useRightSide()) {
            railLp.gravity = Gravity.END or Gravity.BOTTOM
            railLp.marginEnd = dp(10); railLp.marginStart = 0
            wakeLp.gravity = Gravity.END or Gravity.CENTER_VERTICAL
            pillLp.gravity = Gravity.TOP or Gravity.START
            pillLp.marginStart = dp(12); pillLp.marginEnd = 0
        } else {
            railLp.gravity = Gravity.START or Gravity.BOTTOM
            railLp.marginStart = dp(10); railLp.marginEnd = 0
            wakeLp.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            pillLp.gravity = Gravity.TOP or Gravity.END
            pillLp.marginEnd = dp(12); pillLp.marginStart = 0
        }
        railLp.bottomMargin = safeBottom + dp(86)
        pillLp.topMargin = safeTop + dp(14)
        binding.sideRail.layoutParams = railLp
        binding.railWakeTab.layoutParams = wakeLp
        binding.topInfoPill.layoutParams = pillLp
    }

    private fun positionBubble(animate: Boolean) {
        val w = binding.rootLayout.width
        val h = binding.rootLayout.height
        if (w <= 0 || h <= 0) return
        val bw = binding.miniBubble.width.takeIf { it > 0 } ?: dp(44)
        val bh = binding.miniBubble.height.takeIf { it > 0 } ?: dp(44)
        val tx = if (store.settings.bubbleRightEdge) (w - bw - dp(6)).toFloat() else dp(6).toFloat()
        val minY = (safeTop + dp(10)).toFloat()
        val maxY = (h - safeBottom - bh - dp(10)).toFloat().coerceAtLeast(minY)
        val ty = (minY + (maxY - minY) * store.settings.bubbleYFraction).coerceIn(minY, maxY)
        if (animate) binding.miniBubble.animate().x(tx).y(ty).setDuration(170).start()
        else { binding.miniBubble.x = tx; binding.miniBubble.y = ty }
    }

    private fun setupStage() {
        binding.stageView.onSwipeHaptic = { haptic(HapticFeedbackConstants.CLOCK_TICK) }
        binding.stageView.onRequestNavigate = { offset ->
            dismissHint()
            navigateBy(offset)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupBubble() {
        val bubble = binding.miniBubble
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f; var downY = 0f; var sx = 0f; var sy = 0f; var moved = false
        bubble.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; sx = v.x; sy = v.y; moved = false
                    v.animate().alpha(1f).scaleX(1.06f).scaleY(1.06f).setDuration(90).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (abs(dx) > slop || abs(dy) > slop) moved = true
                    if (moved) {
                        val minY = (safeTop + dp(8)).toFloat()
                        val maxY = (binding.rootLayout.height - safeBottom - v.height - dp(8)).toFloat().coerceAtLeast(minY)
                        v.x = (sx + dx).coerceIn(dp(4).toFloat(), (binding.rootLayout.width - v.width - dp(4)).toFloat())
                        v.y = (sy + dy).coerceIn(minY, maxY)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).alpha(0.64f).setDuration(130).start()
                    if (!moved && e.actionMasked == MotionEvent.ACTION_UP) {
                        dismissHint()
                        haptic(HapticFeedbackConstants.CLOCK_TICK)
                        expandControls()
                    } else if (moved) {
                        val right = (v.x + v.width * 0.5f) >= binding.rootLayout.width * 0.5f
                        val minY = (safeTop + dp(10)).toFloat()
                        val maxY = (binding.rootLayout.height - safeBottom - v.height - dp(10)).toFloat().coerceAtLeast(minY)
                        val fy = if (maxY > minY) ((v.y - minY) / (maxY - minY)).coerceIn(0.02f, 0.98f) else 0.24f
                        store.updateSettings { it.copy(bubbleRightEdge = right, bubbleYFraction = fy) }
                        applyLayout()
                        positionBubble(animate = true)
                    }
                    true
                }
                else -> false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupControls() {
        val openHub = View.OnClickListener { collapseControls(true); openHub() }
        binding.btnHub.setOnClickListener(openHub)
        binding.topInfoPill.setOnClickListener(openHub)
        binding.dismissScrim.setOnClickListener { collapseControls(false) }
        binding.railWakeTab.setOnClickListener { expandControls() }

        binding.btnToggleMode.setOnClickListener {
            if (store.activeDeck.kind == DeckKind.RSS) {
                liveWebOverride = !liveWebOverride
                showCurrentItem(animatedOffset = 0)
            } else {
                adHocUrl = null
                activeWebKey()?.let { webManager.reload(it) }
            }
            scheduleCollapse()
        }

        binding.btnBookmark.setOnClickListener {
            val url = currentItemUrl() ?: return@setOnClickListener
            val title = currentItemTitle()
            val added = store.toggleBookmark(title, url, store.activeDeck.title)
            Toast.makeText(this, if (added) "Saved bookmark" else "Removed bookmark", Toast.LENGTH_SHORT).show()
            updateUiLabels()
            scheduleCollapse()
        }

        binding.btnDone.setOnClickListener {
            val id = currentItemId() ?: return@setOnClickListener
            val done = store.toggleDone(id)
            haptic(if (done) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
            updateUiLabels()
            if (store.activeDeck.kind == DeckKind.RSS && !liveWebOverride) {
                articles.getOrNull(activeItemIndex)?.let { bindReader(it) }
            }
            scheduleCollapse()
        }

        binding.btnPrev.setOnClickListener { navigateBy(-1); scheduleCollapse() }
        binding.btnNext.setOnClickListener { navigateBy(1); scheduleCollapse() }

        binding.btnRetry.setOnClickListener {
            activeWebKey()?.let { webManager.reload(it) }
        }
        binding.btnSkipError.setOnClickListener { navigateBy(1) }

        binding.sideRail.onTouchWake = { scheduleCollapse() }
        binding.sideRail.onDragStart = { autoCollapseRunnable?.let { handler.removeCallbacks(it) }; binding.stageView.beginDrag() }
        binding.sideRail.onDragDelta = { binding.stageView.updateDrag(it) }
        binding.sideRail.onDragEnd = { binding.stageView.endDrag(it); scheduleCollapse() }

        // Top grab handle: tap = wake controls, pull = next/prev
        var downY = 0f; var moved = false; var tracker: VelocityTracker? = null
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        binding.topGrabHandle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = e.rawY; moved = false
                    tracker?.recycle(); tracker = VelocityTracker.obtain().apply { addMovement(e) }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    tracker?.addMovement(e)
                    val dy = e.rawY - downY
                    if (!moved && abs(dy) > slop) { moved = true; downY = e.rawY; binding.stageView.beginDrag() }
                    if (moved) binding.stageView.updateDrag(e.rawY - downY)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    tracker?.addMovement(e); tracker?.computeCurrentVelocity(1000)
                    val vy = tracker?.yVelocity ?: 0f
                    tracker?.recycle(); tracker = null
                    if (moved) binding.stageView.endDrag(vy)
                    else if (e.actionMasked == MotionEvent.ACTION_UP) expandControls()
                    true
                }
                else -> false
            }
        }
    }

    private fun setupBack() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (controlsExpanded) { collapseControls(false); return }
                if (adHocUrl != null) { adHocUrl = null; showCurrentItem(0); return }
                if (injectedSource != null) {
                    val key = activeWebKey()
                    if (key != null && webManager.peek(key)?.webView?.canGoBack() == true) {
                        webManager.peek(key)?.webView?.goBack()
                        return
                    }
                    injectedSource = null
                    injectedLabel = null
                    lastSwipeWasInjected = false
                    showCurrentItem(0)
                    return
                }
                if (liveWebOverride && store.activeDeck.kind == DeckKind.RSS) {
                    val key = activeWebKey()
                    if (key != null && webManager.peek(key)?.webView?.canGoBack() == true) {
                        webManager.peek(key)?.webView?.goBack()
                        return
                    }
                    liveWebOverride = false
                    showCurrentItem(0)
                    return
                }
                activeWebKey()?.let { key ->
                    if (webManager.peek(key)?.webView?.canGoBack() == true) {
                        webManager.peek(key)?.webView?.goBack()
                        return
                    }
                }
                isEnabled = false; onBackPressedDispatcher.onBackPressed(); isEnabled = true
            }
        })
    }

    private fun loadActiveDeck(forceRefresh: Boolean) {
        adHocUrl = null
        injectedSource = null
        injectedLabel = null
        lastSwipeWasInjected = false
        liveWebOverride = false
        activeItemIndex = 0
        val deck = store.activeDeck
        binding.errorCard.visibility = View.GONE

        if (deck.kind == DeckKind.RSS) {
            val cached = rssRepo.loadCached(deck.id)
            if (cached.isNotEmpty()) {
                articles = cached
                binding.loadingOverlay.visibility = View.GONE
                showCurrentItem(0)
            } else {
                articles = emptyList()
                binding.loadingOverlay.visibility = View.VISIBLE
                binding.txtLoadingLabel.text = "Loading ${deck.title}…"
            }
            if (forceRefresh || cached.isEmpty()) {
                val targetId = deck.id
                rssExecutor.execute {
                    val fetched = rssRepo.fetchDeck(deck)
                    runOnUiThread {
                        if (isDestroyed || store.activeDeckId != targetId) return@runOnUiThread
                        binding.loadingOverlay.visibility = View.GONE
                        if (fetched.isNotEmpty()) {
                            articles = fetched
                            activeItemIndex = activeItemIndex.coerceIn(0, articles.lastIndex)
                            showCurrentItem(0)
                        } else if (articles.isEmpty()) {
                            binding.errorCard.visibility = View.VISIBLE
                            binding.errorTitle.text = "No stories loaded"
                            binding.errorMessage.text = "Check your connection or refresh the deck."
                        }
                    }
                }
            }
        } else {
            binding.loadingOverlay.visibility = View.GONE
            if (deck.sources.isEmpty()) {
                binding.errorCard.visibility = View.VISIBLE
                binding.errorTitle.text = "${deck.title} is empty"
                binding.errorMessage.text = "Tap the B bubble → Sources to add a site or game."
            } else {
                showCurrentItem(0)
            }
        }
        updateUiLabels()
    }

    private fun refreshChessDailyGames(force: Boolean) {
        val user = store.settings.chessComUsername
        if (!store.settings.chessComAutoInject || user.isBlank()) return
        if (!SiteAccounts.isChessComLoggedIn()) return
        rssExecutor.execute {
            chessRepo.fetchDailyGames(user, force = force)
        }
    }

    private fun navigateBy(offset: Int) {
        adHocUrl = null
        val deck = store.activeDeck
        val count = currentCount()
        if (count <= 0) return

        // On forward scroll inside a Games/Web deck, inject the next active Chess.com multi-day game
        // whenever the user is logged into Chess.com and has daily games available.
        if (offset > 0 && deck.kind != DeckKind.RSS &&
            store.settings.chessComAutoInject &&
            store.settings.chessComUsername.isNotBlank() &&
            SiteAccounts.isChessComLoggedIn() &&
            !lastSwipeWasInjected
        ) {
            val nextDaily: ChessDailyGame? = chessRepo.nextGameToInject(currentItemUrl())
            if (nextDaily != null) {
                injectedSource = DeckSource(
                    id = "chess-daily-${nextDaily.id}",
                    title = nextDaily.displayTitle(),
                    url = nextDaily.url
                )
                injectedLabel = nextDaily.displayTitle()
                lastSwipeWasInjected = true
                liveWebOverride = false
                showCurrentItem(offset)
                flashTopPill()
                refreshChessDailyGames(force = false)
                return
            }
        }

        // Stepping back/forward off an injected card returns cleanly to the deck sequence
        if (injectedSource != null) {
            injectedSource = null
            injectedLabel = null
            if (offset < 0) {
                lastSwipeWasInjected = false
                showCurrentItem(offset)
                flashTopPill()
                return
            }
        }
        lastSwipeWasInjected = false

        val wrappedPastEnd = offset > 0 && deck.kind != DeckKind.RSS && activeItemIndex == count - 1
        if (wrappedPastEnd && store.settings.endlessScrolling) {
            val bonus = pickEndlessBonusGame(deck.sources.map { it.url.lowercase() }.toSet())
            if (bonus != null) {
                injectedSource = bonus
                injectedLabel = "Discover • ${bonus.title}"
                lastSwipeWasInjected = true
                liveWebOverride = false
                showCurrentItem(offset)
                flashTopPill()
                return
            }
        }

        var next = ((activeItemIndex + offset) % count + count) % count
        if (store.settings.skipReadItems && count > 1) {
            var guard = 0
            while (guard < count && isItemDoneAt(next)) {
                next = ((next + offset) % count + count) % count
                guard += 1
            }
        }
        activeItemIndex = next
        liveWebOverride = false
        showCurrentItem(offset)
        flashTopPill()
    }

    private fun pickEndlessBonusGame(existingUrls: Set<String>): DeckSource? {
        val extras = StarterDecks.gameCatalog
            .flatMap { StarterDecks.expandOnboardingSource(it) }
            .distinctBy { it.url.lowercase() }
            .filter { !existingUrls.contains(it.url.lowercase()) }
        if (extras.isEmpty()) return null
        val pick = extras[endlessCursor % extras.size]
        endlessCursor += 1
        return pick
    }

    private fun showCurrentItem(animatedOffset: Int) {
        binding.errorCard.visibility = View.GONE
        val adHoc = adHocUrl
        if (adHoc != null) {
            val e = webManager.getOrCreate("adhoc", adHoc)
            if (e.currentUrl != adHoc) webManager.loadUrlIn("adhoc", adHoc)
            binding.stageView.showView(e.webView, animatedOffset)
            webManager.pauseAllExcept("adhoc")
            updateProgress(e.progress)
            updateUiLabels()
            return
        }

        val injected = injectedSource
        if (injected != null) {
            val key = "inj-${injected.id}"
            val e = webManager.getOrCreate(key, injected.url)
            binding.stageView.showView(e.webView, animatedOffset)
            webManager.pauseAllExcept(key)
            updateProgress(e.progress)
            updateError(e.isLoading, e.error)
            updateUiLabels()
            return
        }

        val deck = store.activeDeck
        if (deck.kind == DeckKind.RSS && !liveWebOverride) {
            val art = articles.getOrNull(activeItemIndex) ?: return
            bindReader(art)
            binding.stageView.showView(readerView, animatedOffset)
            binding.loadProgress.visibility = View.GONE
            webManager.pauseAllExcept(null)
            store.recordHistory(art.title, art.link, art.sourceTitle)
        } else {
            val url = currentItemUrl() ?: return
            val key = activeWebKey() ?: return
            val e = webManager.getOrCreate(key, url)
            binding.stageView.showView(e.webView, animatedOffset)
            webManager.pauseAllExcept(key)
            updateProgress(e.progress)
            updateError(e.isLoading, e.error)
            if (store.settings.preloadNext && deck.kind != DeckKind.RSS && deck.sources.size > 1) {
                val nextSrc = deck.sources[(activeItemIndex + 1) % deck.sources.size]
                handler.postDelayed({ webManager.preload("src-${nextSrc.id}", nextSrc.url) }, 450L)
            }
        }
        updateUiLabels()
    }

    private fun bindReader(article: FeedArticle) {
        readerView.bind(
            article = article,
            theme = store.settings.readerTheme,
            fontSize = store.settings.readerFontSize,
            isDone = store.isDone(article.id),
            isBookmarked = store.isBookmarked(article.link),
            swipeDownNext = store.settings.swipeDownForNext
        )
    }

    private fun updateUiLabels() {
        val count = currentCount()
        val pos = when {
            injectedSource?.id?.startsWith("chess-daily-") == true -> "Daily"
            injectedSource != null -> "∞"
            count > 0 -> "${activeItemIndex + 1}/$count"
            else -> "0/0"
        }
        binding.txtTopTitle.text = currentItemTitle()
        binding.txtTopMeta.text = pos
        binding.txtCounter.text = pos
        binding.txtStreak.text = "🔥 ${store.streak}"

        val isDone = currentItemId()?.let { store.isDone(it) } == true
        binding.topDoneDot.visibility = if (isDone) View.VISIBLE else View.GONE
        binding.bubbleDoneDot.visibility = if (isDone) View.VISIBLE else View.GONE
        binding.btnDone.setBackgroundResource(if (isDone) R.drawable.bg_side_btn_done else R.drawable.bg_side_btn)

        binding.btnToggleMode.visibility = if (store.activeDeck.kind == DeckKind.RSS && adHocUrl == null && injectedSource == null) View.VISIBLE else View.GONE
        binding.btnToggleMode.setImageResource(if (liveWebOverride) R.drawable.ic_book_open else R.drawable.ic_open_external)

        binding.btnNext.setImageResource(if (store.settings.swipeDownForNext) R.drawable.ic_arrow_down else R.drawable.ic_arrow_up)
        binding.btnPrev.setImageResource(if (store.settings.swipeDownForNext) R.drawable.ic_arrow_up else R.drawable.ic_arrow_down)
    }

    private fun currentCount(): Int = if (store.activeDeck.kind == DeckKind.RSS) articles.size else store.activeDeck.sources.size
    private fun currentItemId(): String? = adHocUrl ?: injectedSource?.id ?: if (store.activeDeck.kind == DeckKind.RSS) articles.getOrNull(activeItemIndex)?.id else store.activeDeck.sources.getOrNull(activeItemIndex)?.id
    private fun currentItemUrl(): String? = adHocUrl ?: injectedSource?.url ?: if (store.activeDeck.kind == DeckKind.RSS) articles.getOrNull(activeItemIndex)?.link else store.activeDeck.sources.getOrNull(activeItemIndex)?.url
    private fun currentItemTitle(): String = if (adHocUrl != null) "Web Page" else injectedLabel ?: injectedSource?.title ?: if (store.activeDeck.kind == DeckKind.RSS) articles.getOrNull(activeItemIndex)?.sourceTitle ?: store.activeDeck.title else store.activeDeck.sources.getOrNull(activeItemIndex)?.title ?: store.activeDeck.title
    private fun activeWebKey(): String? = if (adHocUrl != null) "adhoc" else injectedSource?.let { "inj-${it.id}" } ?: if (store.activeDeck.kind == DeckKind.RSS && liveWebOverride) articles.getOrNull(activeItemIndex)?.let { "art-${it.id.hashCode()}" } else if (store.activeDeck.kind != DeckKind.RSS) store.activeDeck.sources.getOrNull(activeItemIndex)?.let { "src-${it.id}" } else null
    private fun isItemDoneAt(idx: Int): Boolean = if (store.activeDeck.kind == DeckKind.RSS) articles.getOrNull(idx)?.let { store.isDone(it.id) } == true else store.activeDeck.sources.getOrNull(idx)?.let { store.isDone(it.id) } == true

    private fun expandControls() {
        autoCollapseRunnable?.let { handler.removeCallbacks(it) }
        controlsExpanded = true
        applyLayout()
        binding.miniBubble.visibility = View.GONE
        binding.railWakeTab.visibility = View.GONE
        binding.dismissScrim.visibility = View.VISIBLE
        binding.sideRail.visibility = View.VISIBLE
        binding.sideRail.alpha = 0f; binding.sideRail.scaleX = 0.88f; binding.sideRail.scaleY = 0.88f
        binding.sideRail.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(170).start()
        binding.topInfoPill.visibility = View.VISIBLE
        binding.topInfoPill.alpha = 0f; binding.topInfoPill.animate().alpha(1f).setDuration(170).start()
        scheduleCollapse()
    }

    private fun collapseControls(immediate: Boolean) {
        autoCollapseRunnable?.let { handler.removeCallbacks(it) }
        controlsExpanded = false
        binding.dismissScrim.visibility = View.GONE
        if (immediate) {
            binding.sideRail.visibility = View.GONE
            binding.topInfoPill.visibility = View.GONE
            updateRestControls()
            return
        }
        binding.sideRail.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(150).withEndAction {
            binding.sideRail.visibility = View.GONE; binding.sideRail.scaleX = 1f; binding.sideRail.scaleY = 1f
            updateRestControls()
        }.start()
        binding.topInfoPill.animate().alpha(0f).setDuration(150).withEndAction { binding.topInfoPill.visibility = View.GONE }.start()
    }

    private fun updateRestControls() {
        if (controlsExpanded) return
        binding.miniBubble.visibility = if (store.settings.controlsMode == ControlsMode.BUBBLE) View.VISIBLE else View.GONE
        binding.railWakeTab.visibility = if (store.settings.controlsMode == ControlsMode.SIDE_RAIL) View.VISIBLE else View.GONE
    }

    private fun scheduleCollapse() {
        autoCollapseRunnable?.let { handler.removeCallbacks(it) }
        if (!store.settings.autoCollapseControls) return
        autoCollapseRunnable = Runnable { collapseControls(false) }.also { handler.postDelayed(it, 3500L) }
    }

    private fun flashTopPill() {
        if (controlsExpanded) return
        binding.topInfoPill.visibility = View.VISIBLE
        binding.topInfoPill.alpha = 0f
        binding.topInfoPill.animate().alpha(1f).setDuration(150).withEndAction {
            handler.postDelayed({
                if (!controlsExpanded && !isDestroyed) {
                    binding.topInfoPill.animate().alpha(0f).setDuration(240).withEndAction {
                        if (!controlsExpanded) binding.topInfoPill.visibility = View.GONE
                    }.start()
                }
            }, 1500L)
        }.start()
    }

    private fun updateProgress(p: Int) {
        if (p in 1..99) {
            binding.loadProgress.visibility = View.VISIBLE
            binding.loadProgress.progress = p
        } else {
            binding.loadProgress.visibility = View.GONE
        }
    }

    private fun updateError(loading: Boolean, err: String?) {
        if (!loading && !err.isNullOrBlank()) {
            binding.errorCard.visibility = View.VISIBLE
            binding.errorTitle.text = "Couldn't load ${currentItemTitle()}"
            binding.errorMessage.text = err
        } else {
            binding.errorCard.visibility = View.GONE
        }
    }

    private fun applySettingsToUi() {
        binding.stageView.swipeDownForNext = store.settings.swipeDownForNext
        binding.stageView.twoFingerSwipeEnabled = store.settings.twoFingerSwipe
        applyLayout()
        positionBubble(false)
        updateUiLabels()
        if (!controlsExpanded) updateRestControls()
        if (store.activeDeck.kind == DeckKind.RSS && !liveWebOverride) {
            articles.getOrNull(activeItemIndex)?.let { bindReader(it) }
        }
    }

    private fun maybeShowHint() {
        if (store.settings.showHintSeen) return
        binding.hintPill.visibility = View.VISIBLE
        binding.hintPill.setOnClickListener { dismissHint() }
        handler.postDelayed({ dismissHint() }, 6000L)
    }

    private fun dismissHint() {
        if (binding.hintPill.visibility == View.VISIBLE) {
            binding.hintPill.animate().alpha(0f).setDuration(200).withEndAction { binding.hintPill.visibility = View.GONE }.start()
        }
        if (!store.settings.showHintSeen) store.updateSettings { it.copy(showHintSeen = true) }
    }

    private fun openHub() {
        if (supportFragmentManager.findFragmentByTag("bt_hub") != null) return
        HubBottomSheet(
            store = store,
            currentUrl = currentItemUrl().orEmpty(),
            onSelectDeck = { loadActiveDeck(forceRefresh = true) },
            onOpenUrl = { url ->
                injectedSource = null
                injectedLabel = null
                adHocUrl = url
                showCurrentItem(0)
            },
            onRefreshDeck = { loadActiveDeck(forceRefresh = true) },
            onOpenSettings = {
                settingsLauncher.launch(Intent(this, SettingsActivity::class.java))
            },
            onAccountCleared = { domain -> webManager.reloadDomain(domain) }
        ).show(supportFragmentManager, "bt_hub")
    }

    private fun haptic(type: Int) {
        if (store.settings.hapticsEnabled) runCatching { binding.rootLayout.performHapticFeedback(type) }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onPause() { super.onPause(); webManager.onPause() }
    override fun onResume() {
        super.onResume()
        store.reload()
        applySettingsToUi()
        webManager.onResume(activeWebKey())
        refreshChessDailyGames(force = false)
    }
    override fun onDestroy() {
        rssExecutor.shutdownNow()
        autoCollapseRunnable?.let { handler.removeCallbacks(it) }
        webManager.destroyAll()
        super.onDestroy()
    }
}
