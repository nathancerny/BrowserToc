package com.browsertoc.app

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.browsertoc.app.data.ChessComRepository
import com.browsertoc.app.data.ControlsMode
import com.browsertoc.app.data.ControlsSide
import com.browsertoc.app.data.DeckStore
import com.browsertoc.app.data.ReaderFontSize
import com.browsertoc.app.data.ReaderTheme
import com.browsertoc.app.data.SiteAccounts
import com.browsertoc.app.databinding.ActivitySettingsBinding
import java.util.concurrent.Executors

/**
 * Dedicated full-screen Settings view for BrowserToc.
 * Changes persist immediately to SharedPreferences; MainActivity refreshes on resume.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var store: DeckStore
    private val chessRepo = ChessComRepository()
    private val executor = Executors.newSingleThreadExecutor()

    private val onboardingLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == RESULT_OK) {
            store.reload()
            bindAll()
            setResult(RESULT_OK, Intent().putExtra(EXTRA_DECK_CHANGED, true))
            Toast.makeText(this, "Game setup updated", Toast.LENGTH_SHORT).show()
        }
    }

    private val updatedDomains = linkedSetOf<String>()
    private val loginsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val domains = res.data?.getStringArrayListExtra(LoginsActivity.EXTRA_UPDATED_DOMAINS)
        if (!domains.isNullOrEmpty()) {
            updatedDomains.addAll(domains)
            setResult(RESULT_OK, Intent().putStringArrayListExtra(EXTRA_UPDATED_DOMAINS, ArrayList(updatedDomains)))
        }
        updateLoginsSummary()
        updateChessStatusBadge()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        store = DeckStore(this)

        ViewCompat.setOnApplyWindowInsetsListener(binding.settingsRoot) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            binding.settingsRoot.setPadding(sys.left, sys.top, sys.right, maxOf(sys.bottom, ime.bottom))
            insets
        }

        binding.btnSettingsBack.setOnClickListener { finish() }
        bindAll()
    }

    override fun onResume() {
        super.onResume()
        updateLoginsSummary()
        updateChessStatusBadge()
    }

    private fun bindAll() {
        val s = store.settings

        // App Logins summary + launcher
        updateLoginsSummary()
        binding.btnManageLogins.setOnClickListener {
            loginsLauncher.launch(Intent(this, LoginsActivity::class.java))
        }

        // Scroll mode (Endless vs Selected Only)
        val scrollBtns = listOf(binding.btnScrollEndless, binding.btnScrollSelectedOnly)
        fun updateScrollUi(endless: Boolean) {
            styleGroup(scrollBtns, if (endless) 0 else 1)
            binding.txtScrollModeHint.text = if (endless) {
                "Loops your selected games and mixes in more games & puzzle feeds as you scroll."
            } else {
                "Strictly cycles through only your selected sites (no extra decks mixed in)."
            }
        }
        updateScrollUi(s.endlessScrolling)
        binding.btnScrollEndless.setOnClickListener {
            store.updateSettings { it.copy(endlessScrolling = true) }
            updateScrollUi(true)
            markChanged()
        }
        binding.btnScrollSelectedOnly.setOnClickListener {
            store.updateSettings { it.copy(endlessScrolling = false) }
            updateScrollUi(false)
            markChanged()
        }

        binding.btnEditOnboarding.setOnClickListener {
            onboardingLauncher.launch(
                Intent(this, OnboardingActivity::class.java)
                    .putExtra(OnboardingActivity.EXTRA_EDIT_MODE, true)
            )
        }

        binding.switchSkipRead.setOnCheckedChangeListener(null)
        binding.switchSkipRead.isChecked = s.skipReadItems
        binding.switchSkipRead.setOnCheckedChangeListener { _, checked ->
            store.updateSettings { it.copy(skipReadItems = checked) }
            markChanged()
        }

        // Chess.com Daily Games
        updateChessStatusBadge()
        binding.switchChessAutoInject.setOnCheckedChangeListener(null)
        binding.switchChessAutoInject.isChecked = s.chessComAutoInject
        binding.switchChessAutoInject.setOnCheckedChangeListener { _, checked ->
            store.updateSettings { it.copy(chessComAutoInject = checked) }
            markChanged()
        }
        binding.inputChessUsername.setText(s.chessComUsername)
        binding.btnTestChess.setOnClickListener {
            val username = binding.inputChessUsername.text?.toString().orEmpty().trim().removePrefix("@")
            store.updateSettings { it.copy(chessComUsername = username) }
            markChanged()
            if (username.isBlank()) {
                binding.txtChessCheckResult.visibility = View.VISIBLE
                binding.txtChessCheckResult.setTextColor(ContextCompat.getColor(this, R.color.bt_text_secondary))
                binding.txtChessCheckResult.text = "Username cleared. Daily game injection paused."
                return@setOnClickListener
            }
            binding.txtChessCheckResult.visibility = View.VISIBLE
            binding.txtChessCheckResult.setTextColor(ContextCompat.getColor(this, R.color.bt_text_secondary))
            binding.txtChessCheckResult.text = "Checking active daily games for $username…"
            executor.execute {
                val res = chessRepo.fetchDailyGames(username, force = true)
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    res.onSuccess { games ->
                        val yourTurn = games.count { it.isYourTurn }
                        binding.txtChessCheckResult.setTextColor(ContextCompat.getColor(this, R.color.bt_emerald_text))
                        binding.txtChessCheckResult.text = if (games.isEmpty()) {
                            "Connected to @$username — no active multi-day games right now."
                        } else {
                            "Found ${games.size} active daily game(s) ($yourTurn your turn)!"
                        }
                    }.onFailure { err ->
                        binding.txtChessCheckResult.setTextColor(ContextCompat.getColor(this, R.color.bt_danger))
                        binding.txtChessCheckResult.text = err.message ?: "Could not reach Chess.com API."
                    }
                }
            }
        }
        binding.btnSignInChess.setOnClickListener {
            loginsLauncher.launch(
                Intent(this, LoginWebViewActivity::class.java)
                    .putExtra(LoginWebViewActivity.EXTRA_SITE_NAME, "Chess.com")
                    .putExtra(LoginWebViewActivity.EXTRA_DOMAIN, "chess.com")
                    .putExtra(LoginWebViewActivity.EXTRA_LOGIN_URL, "https://www.chess.com/login")
            )
        }

        // Controls & Gestures
        val modes = listOf(binding.btnModeBubble, binding.btnModeRail, binding.btnModeGestures)
        styleGroup(modes, s.controlsMode.ordinal)
        modes.forEachIndexed { idx, tv ->
            tv.setOnClickListener {
                store.updateSettings { it.copy(controlsMode = ControlsMode.values()[idx]) }
                styleGroup(modes, idx)
                markChanged()
            }
        }

        val sides = listOf(binding.btnSideRight, binding.btnSideLeft)
        styleGroup(sides, s.controlsSide.ordinal)
        sides.forEachIndexed { idx, tv ->
            tv.setOnClickListener {
                val side = ControlsSide.values()[idx]
                store.updateSettings { it.copy(controlsSide = side, bubbleRightEdge = side == ControlsSide.RIGHT) }
                styleGroup(sides, idx)
                markChanged()
            }
        }

        bindSwitch(binding.switchAutoCollapse, s.autoCollapseControls) { c ->
            store.updateSettings { it.copy(autoCollapseControls = c) }
            markChanged()
        }
        bindSwitch(binding.switchSwipeDown, s.swipeDownForNext) { c ->
            store.updateSettings { it.copy(swipeDownForNext = c) }
            markChanged()
        }
        bindSwitch(binding.switchTwoFinger, s.twoFingerSwipe) { c ->
            store.updateSettings { it.copy(twoFingerSwipe = c) }
            markChanged()
        }
        bindSwitch(binding.switchHaptics, s.hapticsEnabled) { c ->
            store.updateSettings { it.copy(hapticsEnabled = c) }
            markChanged()
        }

        // Reader Appearance
        val themes = listOf(binding.btnThemeDark, binding.btnThemeLight, binding.btnThemeSepia)
        styleGroup(themes, s.readerTheme.ordinal)
        themes.forEachIndexed { idx, tv ->
            tv.setOnClickListener {
                store.updateSettings { it.copy(readerTheme = ReaderTheme.values()[idx]) }
                styleGroup(themes, idx)
                markChanged()
            }
        }

        val fonts = listOf(binding.btnFontSmall, binding.btnFontMedium, binding.btnFontLarge)
        styleGroup(fonts, s.readerFontSize.ordinal)
        fonts.forEachIndexed { idx, tv ->
            tv.setOnClickListener {
                store.updateSettings { it.copy(readerFontSize = ReaderFontSize.values()[idx]) }
                styleGroup(fonts, idx)
                markChanged()
            }
        }

        // Browser & Data
        bindSwitch(binding.switchPreload, s.preloadNext) { c ->
            store.updateSettings { it.copy(preloadNext = c) }
            markChanged()
        }
        bindSwitch(binding.switchDesktopUa, s.desktopUserAgent) { c ->
            store.updateSettings { it.copy(desktopUserAgent = c) }
            setResult(RESULT_OK, Intent().putExtra(EXTRA_UA_CHANGED, true))
        }

        binding.btnResetToday.setOnClickListener {
            store.resetToday()
            markChanged()
            Toast.makeText(this, "Cleared today's read/done marks", Toast.LENGTH_SHORT).show()
        }

        binding.btnRestoreDefaults.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Restore Starter Decks?")
                .setMessage("This resets your deck list back to the default starter decks.")
                .setPositiveButton("Restore") { _, _ ->
                    store.restoreDefaults()
                    setResult(RESULT_OK, Intent().putExtra(EXTRA_DECK_CHANGED, true))
                    Toast.makeText(this, "Restored starter decks", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun updateLoginsSummary() {
        val accounts = SiteAccounts.listForSelectedApps(store.decks)
        val signedIn = accounts.count { it.hasCookies }
        binding.txtSettingsLoginsSummary.text = "$signedIn / ${accounts.size} signed in"
        binding.txtSettingsLoginsSummary.setTextColor(
            ContextCompat.getColor(this, if (signedIn > 0) R.color.bt_emerald_text else R.color.bt_text_secondary)
        )
    }

    private fun updateChessStatusBadge() {
        val loggedIn = SiteAccounts.isChessComLoggedIn()
        binding.txtChessLoginStatus.text = if (loggedIn) "Signed in ✓" else "Not signed in"
        binding.txtChessLoginStatus.setTextColor(
            ContextCompat.getColor(this, if (loggedIn) R.color.bt_emerald_text else R.color.bt_text_secondary)
        )
    }

    private fun bindSwitch(sw: com.google.android.material.switchmaterial.SwitchMaterial, value: Boolean, onChange: (Boolean) -> Unit) {
        sw.setOnCheckedChangeListener(null)
        sw.isChecked = value
        sw.setOnCheckedChangeListener { _, checked -> onChange(checked) }
    }

    private fun styleGroup(buttons: List<TextView>, activeIdx: Int) {
        buttons.forEachIndexed { i, tv ->
            if (i == activeIdx) {
                tv.setBackgroundResource(R.drawable.bg_btn_primary_rounded)
                tv.setTextColor(ContextCompat.getColor(this, R.color.bt_text_primary))
            } else {
                tv.background = null
                tv.setTextColor(ContextCompat.getColor(this, R.color.bt_text_secondary))
            }
        }
    }

    private fun markChanged() {
        setResult(RESULT_OK)
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_UA_CHANGED = "ua_changed"
        const val EXTRA_DECK_CHANGED = "deck_changed"
        const val EXTRA_OPEN_URL = "open_url"
        const val EXTRA_UPDATED_DOMAINS = "updated_domains"
    }
}
