package com.browsertoc.app

import android.app.AlertDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.browsertoc.app.data.DeckSource
import com.browsertoc.app.data.DeckStore
import com.browsertoc.app.data.SiteAccounts
import com.browsertoc.app.data.StarterDecks
import com.browsertoc.app.databinding.ActivityOnboardingBinding

/**
 * First-run (and re-runnable) onboarding wizard:
 * 1. User selects their normal game sites (+ optional custom URLs).
 * 2. Optional Chess.com username for auto-injecting active multi-day daily games when logged in.
 * 3. User chooses Endless Scrolling vs Only Selected Sites.
 */
class OnboardingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnboardingBinding
    private lateinit var store: DeckStore

    private val availableSites = mutableListOf<DeckSource>()
    private val selectedIds = linkedSetOf<String>()
    private var endlessScrolling = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        store = DeckStore(this)
        val isEditing = intent.getBooleanExtra(EXTRA_EDIT_MODE, false)

        ViewCompat.setOnApplyWindowInsetsListener(binding.onboardingRoot) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            binding.onboardingRoot.setPadding(sys.left, sys.top, sys.right, maxOf(sys.bottom, ime.bottom))
            insets
        }

        if (isEditing) {
            binding.txtOnboardingTitle.text = "Your Game Setup"
            binding.btnFinishOnboarding.text = "Save Setup"
            binding.btnCloseOnboarding.visibility = View.VISIBLE
            binding.btnCloseOnboarding.setOnClickListener { finish() }
        }

        // Load catalog + any custom games already saved in My Games (excluding expanded pack items)
        availableSites.addAll(StarterDecks.gameCatalog)
        val packUrls = StarterDecks.nytGamesPack.map { it.url.lowercase() }.toSet()
        val existingMyGames = store.decks.firstOrNull { it.id == DeckStore.MY_GAMES_DECK_ID }?.sources.orEmpty()
        for (src in existingMyGames) {
            val u = src.url.lowercase()
            if (!packUrls.contains(u) && availableSites.none { it.url.equals(src.url, ignoreCase = true) }) {
                availableSites.add(src)
            }
        }

        if (store.settings.selectedGameIds.isNotEmpty()) {
            selectedIds.addAll(store.settings.selectedGameIds)
        } else {
            // Sensible initial picks so the user can just tap Start Playing or toggle sites
            selectedIds.addAll(listOf("g-nyt-games", "g-cluesbysam", "g-2048", "g-minesweeper", "g-sudoku", "g-chesscom"))
        }

        endlessScrolling = store.settings.endlessScrolling
        binding.inputOnboardingChessUser.setText(store.settings.chessComUsername)

        renderSites()
        updateScrollModeUi()
        updateChessCardVisibility()

        binding.btnAddCustomGame.setOnClickListener { showAddCustomDialog() }
        binding.cardScrollEndless.setOnClickListener {
            endlessScrolling = true
            updateScrollModeUi()
        }
        binding.cardScrollSelectedOnly.setOnClickListener {
            endlessScrolling = false
            updateScrollModeUi()
        }

        binding.btnFinishOnboarding.setOnClickListener {
            val picked = availableSites.filter { selectedIds.contains(it.id) }
            if (picked.isEmpty()) {
                Toast.makeText(this, "Pick at least 1 game site to continue", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val chessUser = binding.inputOnboardingChessUser.text?.toString().orEmpty().trim()
            store.applyOnboardingSelection(
                selectedSources = picked,
                endlessScrolling = endlessScrolling,
                chessComUsername = chessUser
            )
            setResult(RESULT_OK)
            finish()
        }
    }

    private fun renderSites() {
        val container = binding.siteListContainer
        container.removeAllViews()
        val inflater = LayoutInflater.from(this)
        for (src in availableSites) {
            val row = inflater.inflate(R.layout.item_onboarding_site, container, false)
            val titleTv = row.findViewById<TextView>(R.id.txtSiteTitle)
            val metaTv = row.findViewById<TextView>(R.id.txtSiteMeta)
            val chk = row.findViewById<CheckBox>(R.id.chkSite)
            val card = row.findViewById<LinearLayout>(R.id.onboardingSiteCard)

            val host = SiteAccounts.extractHost(src.url) ?: src.url
            titleTv.text = src.title
            metaTv.text = if (src.tags.isNotBlank()) "$host • ${src.tags}" else host

            fun paint() {
                val on = selectedIds.contains(src.id)
                chk.isChecked = on
                card.setBackgroundResource(if (on) R.drawable.bg_chip_active else R.drawable.bg_card)
            }
            paint()

            card.setOnClickListener {
                if (selectedIds.contains(src.id)) {
                    selectedIds.remove(src.id)
                } else {
                    selectedIds.add(src.id)
                }
                paint()
                updateSelectedCount()
                updateChessCardVisibility()
            }
            container.addView(row)
        }
        updateSelectedCount()
    }

    private fun updateSelectedCount() {
        val n = selectedIds.size
        binding.txtSelectedCount.text = if (n == 1) "1 selected" else "$n selected"
    }

    private fun updateChessCardVisibility() {
        val hasChess = availableSites.any {
            selectedIds.contains(it.id) && it.url.contains("chess.com", ignoreCase = true)
        }
        binding.cardChessSetup.visibility = if (hasChess) View.VISIBLE else View.GONE
    }

    private fun updateScrollModeUi() {
        binding.radioEndless.isChecked = endlessScrolling
        binding.radioSelectedOnly.isChecked = !endlessScrolling
        binding.cardScrollEndless.setBackgroundResource(if (endlessScrolling) R.drawable.bg_chip_active else R.drawable.bg_card)
        binding.cardScrollSelectedOnly.setBackgroundResource(if (!endlessScrolling) R.drawable.bg_chip_active else R.drawable.bg_card)
        binding.txtOnboardingTitle.setTextColor(ContextCompat.getColor(this, R.color.bt_text_primary))
    }

    private fun showAddCustomDialog() {
        val titleInput = EditText(this).apply { hint = "Game name (e.g., Sudoku.com)" }
        val urlInput = EditText(this).apply { hint = "https://example.com" }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 20, 48, 8)
            addView(titleInput)
            addView(urlInput)
        }
        AlertDialog.Builder(this)
            .setTitle("Add Custom Game Site")
            .setView(wrap)
            .setPositiveButton("Add") { _, _ ->
                val cleanUrl = DeckStore.normalizeUrl(urlInput.text.toString())
                if (cleanUrl == null) {
                    Toast.makeText(this, "Enter a valid website URL", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val name = titleInput.text.toString().trim()
                    .ifBlank { SiteAccounts.extractHost(cleanUrl) ?: "Custom Game" }
                val newSrc = DeckSource(
                    id = "custom-${System.currentTimeMillis()}",
                    title = name,
                    url = cleanUrl,
                    tags = "Custom site"
                )
                availableSites.add(newSrc)
                selectedIds.add(newSrc.id)
                renderSites()
                updateChessCardVisibility()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    companion object {
        const val EXTRA_EDIT_MODE = "edit_mode"
    }
}
