package com.browsertoc.app.ui

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.browsertoc.app.R
import com.browsertoc.app.data.ControlsMode
import com.browsertoc.app.data.Deck
import com.browsertoc.app.data.DeckKind
import com.browsertoc.app.data.DeckStore
import com.browsertoc.app.data.ReaderTheme
import com.browsertoc.app.data.SiteAccounts
import com.browsertoc.app.databinding.BottomSheetHubBinding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

class HubBottomSheet(
    private val store: DeckStore,
    private val currentUrl: String,
    private val onSelectDeck: (deckId: String) -> Unit,
    private val onOpenUrl: (url: String) -> Unit,
    private val onRefreshDeck: () -> Unit,
    private val onSettingsChanged: (uaChanged: Boolean) -> Unit,
    private val onAccountCleared: (domain: String) -> Unit
) : BottomSheetDialogFragment() {

    private var _binding: BottomSheetHubBinding? = null
    private val binding get() = _binding!!
    private var savedSubTab = 0 // 0=bookmarks, 1=history, 2=logins

    override fun getTheme(): Int = R.style.Theme_BrowserToc_BottomSheetDialog

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = BottomSheetHubBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onStart() {
        super.onStart()
        (dialog as? BottomSheetDialog)?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.let {
            BottomSheetBehavior.from(it).apply {
                state = BottomSheetBehavior.STATE_EXPANDED
                skipCollapsed = true
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        refreshHeader()
        setupAddressAndUtility()
        setupTabs()
        setupDecksTab()
        setupSourcesTab()
        setupSavedTab()
        setupSettingsTab()
    }

    private fun refreshHeader() {
        val d = store.activeDeck
        binding.txtHubSubtitle.text = "${d.title} • ${d.kind.name}"
        binding.txtHubStreak.text = "🔥 ${store.streak}"
    }

    private fun setupAddressAndUtility() {
        fun go() {
            val raw = binding.inputAddressBar.text.toString().trim()
            if (raw.isEmpty()) return
            val target = if (raw.contains('.') && !raw.contains(' ')) {
                DeckStore.normalizeUrl(raw) ?: return
            } else {
                "https://duckduckgo.com/?q=" + Uri.encode(raw)
            }
            onOpenUrl(target)
            dismiss()
        }
        binding.btnGoUrl.setOnClickListener { go() }
        binding.inputAddressBar.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) { go(); true } else false
        }

        binding.btnRefreshDeck.setOnClickListener {
            onRefreshDeck()
            dismiss()
        }

        binding.btnExportDeck.setOnClickListener {
            val json = store.exportDeckJson(store.activeDeck)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, json)
                putExtra(Intent.EXTRA_SUBJECT, "BrowserToc Deck: ${store.activeDeck.title}")
            }
            startActivity(Intent.createChooser(intent, "Share Deck JSON"))
        }

        binding.btnOpenExternal.setOnClickListener {
            if (currentUrl.startsWith("http")) {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl))) }
            }
        }
    }

    private fun setupTabs() {
        fun select(idx: Int) {
            binding.sectionDecks.visibility = if (idx == 0) View.VISIBLE else View.GONE
            binding.sectionSources.visibility = if (idx == 1) View.VISIBLE else View.GONE
            binding.sectionSaved.visibility = if (idx == 2) View.VISIBLE else View.GONE
            binding.sectionSettings.visibility = if (idx == 3) View.VISIBLE else View.GONE

            val tabs = listOf(binding.tabDecks, binding.tabSources, binding.tabSaved, binding.tabSettings)
            tabs.forEachIndexed { i, tv ->
                if (i == idx) {
                    tv.setBackgroundResource(R.drawable.bg_btn_primary_rounded)
                    tv.setTextColor(ContextCompat.getColor(requireContext(), R.color.bt_text_primary))
                } else {
                    tv.background = null
                    tv.setTextColor(ContextCompat.getColor(requireContext(), R.color.bt_text_secondary))
                }
            }
            if (idx == 0) refreshDecks()
            if (idx == 1) refreshSources()
            if (idx == 2) refreshSaved()
        }
        binding.tabDecks.setOnClickListener { select(0) }
        binding.tabSources.setOnClickListener { select(1) }
        binding.tabSaved.setOnClickListener { select(2) }
        binding.tabSettings.setOnClickListener { select(3) }
    }

    private fun setupDecksTab() {
        binding.rvDecks.layoutManager = LinearLayoutManager(requireContext())
        binding.btnNewDeck.setOnClickListener { showNewDeckDialog() }
        binding.btnImportDeck.setOnClickListener { showImportDialog() }
        refreshDecks()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun refreshDecks() {
        binding.rvDecks.adapter = object : RecyclerView.Adapter<DeckVH>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DeckVH =
                DeckVH(LayoutInflater.from(parent.context).inflate(R.layout.item_deck, parent, false))

            override fun getItemCount(): Int = store.decks.size

            override fun onBindViewHolder(holder: DeckVH, position: Int) {
                val deck = store.decks[position]
                holder.badge.text = when (deck.kind) {
                    DeckKind.RSS -> "R"
                    DeckKind.GAMES -> "G"
                    DeckKind.WEB -> "W"
                }
                holder.title.text = deck.title
                val label = when (deck.kind) {
                    DeckKind.RSS -> "RSS Reader"
                    DeckKind.GAMES -> "Web Games"
                    DeckKind.WEB -> "Web Deck"
                }
                holder.meta.text = "$label • ${deck.sources.size} sources"
                holder.active.visibility = if (deck.id == store.activeDeckId) View.VISIBLE else View.GONE
                holder.clickZone.setOnClickListener {
                    store.setActiveDeck(deck.id)
                    onSelectDeck(deck.id)
                    dismiss()
                }
                holder.remove.setOnClickListener {
                    if (store.removeDeck(deck.id)) {
                        refreshHeader()
                        refreshDecks()
                        onSelectDeck(store.activeDeckId)
                    } else {
                        Toast.makeText(requireContext(), "Keep at least 1 deck", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private class DeckVH(v: View) : RecyclerView.ViewHolder(v) {
        val badge: TextView = v.findViewById(R.id.txtDeckBadge)
        val clickZone: View = v.findViewById(R.id.deckClickZone)
        val title: TextView = v.findViewById(R.id.txtDeckTitle)
        val meta: TextView = v.findViewById(R.id.txtDeckMeta)
        val active: TextView = v.findViewById(R.id.txtActiveDeck)
        val remove: ImageButton = v.findViewById(R.id.btnDeckRemove)
    }

    private fun setupSourcesTab() {
        binding.rvSources.layoutManager = LinearLayoutManager(requireContext())
        binding.btnAddSource.setOnClickListener {
            val title = binding.inputSourceTitle.text.toString().trim()
            val url = binding.inputSourceUrl.text.toString().trim()
            val added = store.addSourceToDeck(store.activeDeckId, title, url)
            if (added != null) {
                binding.inputSourceTitle.text?.clear()
                binding.inputSourceUrl.text?.clear()
                refreshSources()
                onRefreshDeck()
                Toast.makeText(requireContext(), "Added ${added.title}", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(requireContext(), "Enter a valid URL", Toast.LENGTH_SHORT).show()
            }
        }
        refreshSources()
    }

    private fun refreshSources() {
        val deck = store.activeDeck
        binding.txtSourcesHeading.text = "${deck.title} (${deck.kind.name}) — ${deck.sources.size} sources"
        val items = deck.sources.toList()
        binding.rvSources.adapter = object : RecyclerView.Adapter<SavedVH>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SavedVH =
                SavedVH(LayoutInflater.from(parent.context).inflate(R.layout.item_saved, parent, false))

            override fun getItemCount(): Int = items.size

            override fun onBindViewHolder(holder: SavedVH, position: Int) {
                val src = items[position]
                holder.title.text = src.title
                holder.meta.text = src.url
                holder.action.text = "Remove"
                holder.action.setOnClickListener {
                    store.removeSource(deck.id, src.id)
                    refreshSources()
                    onRefreshDeck()
                }
                holder.clickZone.setOnClickListener {
                    if (deck.kind != DeckKind.RSS) {
                        onOpenUrl(src.url)
                        dismiss()
                    }
                }
            }
        }
    }

    private fun setupSavedTab() {
        binding.rvSaved.layoutManager = LinearLayoutManager(requireContext())
        fun pickSub(i: Int) {
            savedSubTab = i
            val btns = listOf(binding.btnSubBookmarks, binding.btnSubHistory, binding.btnSubAccounts)
            btns.forEachIndexed { idx, tv ->
                tv.setBackgroundResource(if (idx == i) R.drawable.bg_chip_active else R.drawable.bg_chip_inactive)
                tv.setTextColor(ContextCompat.getColor(requireContext(), if (idx == i) R.color.bt_text_primary else R.color.bt_text_secondary))
            }
            refreshSaved()
        }
        binding.btnSubBookmarks.setOnClickListener { pickSub(0) }
        binding.btnSubHistory.setOnClickListener { pickSub(1) }
        binding.btnSubAccounts.setOnClickListener { pickSub(2) }
        refreshSaved()
    }

    private fun refreshSaved() {
        when (savedSubTab) {
            0, 1 -> {
                val list = if (savedSubTab == 0) store.bookmarks else store.history
                binding.txtSavedEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                binding.txtSavedEmpty.text = if (savedSubTab == 0) "No bookmarks yet." else "No history yet."
                binding.rvSaved.adapter = object : RecyclerView.Adapter<SavedVH>() {
                    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SavedVH =
                        SavedVH(LayoutInflater.from(parent.context).inflate(R.layout.item_saved, parent, false))

                    override fun getItemCount(): Int = list.size

                    override fun onBindViewHolder(holder: SavedVH, position: Int) {
                        val e = list[position]
                        holder.title.text = e.title
                        holder.meta.text = if (e.source.isNotBlank()) "${e.source} • ${e.url}" else e.url
                        holder.action.text = "Open"
                        val open = View.OnClickListener { onOpenUrl(e.url); dismiss() }
                        holder.action.setOnClickListener(open)
                        holder.clickZone.setOnClickListener(open)
                    }
                }
            }
            2 -> {
                val list = SiteAccounts.listForDecks(store.decks)
                binding.txtSavedEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                binding.txtSavedEmpty.text = "Add a Web/Games deck to manage site logins."
                binding.rvSaved.adapter = object : RecyclerView.Adapter<SavedVH>() {
                    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SavedVH =
                        SavedVH(LayoutInflater.from(parent.context).inflate(R.layout.item_saved, parent, false))

                    override fun getItemCount(): Int = list.size

                    override fun onBindViewHolder(holder: SavedVH, position: Int) {
                        val a = list[position]
                        holder.title.text = a.name
                        holder.meta.text = "${a.domain} • ${if (a.hasCookies) "Cookies saved" else "Not signed in"}"
                        holder.action.text = if (a.hasCookies) "Clear" else "Open"
                        holder.action.setOnClickListener {
                            if (a.hasCookies) {
                                SiteAccounts.clearDomain(a.domain)
                                onAccountCleared(a.domain)
                                refreshSaved()
                                Toast.makeText(requireContext(), "Cleared cookies for ${a.domain}", Toast.LENGTH_SHORT).show()
                            } else {
                                onOpenUrl(a.loginUrl)
                                dismiss()
                            }
                        }
                        holder.clickZone.setOnClickListener { onOpenUrl(a.loginUrl); dismiss() }
                    }
                }
            }
        }
    }

    private class SavedVH(v: View) : RecyclerView.ViewHolder(v) {
        val clickZone: View = v.findViewById(R.id.savedClickZone)
        val title: TextView = v.findViewById(R.id.txtSavedTitle)
        val meta: TextView = v.findViewById(R.id.txtSavedMeta)
        val action: TextView = v.findViewById(R.id.btnSavedAction)
    }

    private fun setupSettingsTab() {
        val s = store.settings
        fun styleTriple(buttons: List<TextView>, activeIdx: Int) {
            buttons.forEachIndexed { i, tv ->
                if (i == activeIdx) {
                    tv.setBackgroundResource(R.drawable.bg_btn_primary_rounded)
                    tv.setTextColor(ContextCompat.getColor(requireContext(), R.color.bt_text_primary))
                } else {
                    tv.background = null
                    tv.setTextColor(ContextCompat.getColor(requireContext(), R.color.bt_text_secondary))
                }
            }
        }

        val themes = listOf(binding.btnThemeDark, binding.btnThemeLight, binding.btnThemeSepia)
        styleTriple(themes, s.readerTheme.ordinal)
        themes.forEachIndexed { i, tv ->
            tv.setOnClickListener {
                store.updateSettings { it.copy(readerTheme = ReaderTheme.values()[i]) }
                styleTriple(themes, i)
                onSettingsChanged(false)
            }
        }

        val modes = listOf(binding.btnModeBubble, binding.btnModeRail, binding.btnModeGestures)
        styleTriple(modes, s.controlsMode.ordinal)
        modes.forEachIndexed { i, tv ->
            tv.setOnClickListener {
                store.updateSettings { it.copy(controlsMode = ControlsMode.values()[i]) }
                styleTriple(modes, i)
                onSettingsChanged(false)
            }
        }

        binding.switchAutoCollapse.isChecked = s.autoCollapseControls
        binding.switchSwipeDown.isChecked = s.swipeDownForNext
        binding.switchTwoFinger.isChecked = s.twoFingerSwipe
        binding.switchSkipRead.isChecked = s.skipReadItems
        binding.switchDesktopUa.isChecked = s.desktopUserAgent

        binding.switchAutoCollapse.setOnCheckedChangeListener { _, c ->
            store.updateSettings { it.copy(autoCollapseControls = c) }; onSettingsChanged(false)
        }
        binding.switchSwipeDown.setOnCheckedChangeListener { _, c ->
            store.updateSettings { it.copy(swipeDownForNext = c) }; onSettingsChanged(false)
        }
        binding.switchTwoFinger.setOnCheckedChangeListener { _, c ->
            store.updateSettings { it.copy(twoFingerSwipe = c) }; onSettingsChanged(false)
        }
        binding.switchSkipRead.setOnCheckedChangeListener { _, c ->
            store.updateSettings { it.copy(skipReadItems = c) }; onSettingsChanged(false)
        }
        binding.switchDesktopUa.setOnCheckedChangeListener { _, c ->
            store.updateSettings { it.copy(desktopUserAgent = c) }; onSettingsChanged(true)
        }

        binding.btnRestoreDefaults.setOnClickListener {
            store.restoreDefaults()
            refreshHeader()
            refreshDecks()
            onSelectDeck(store.activeDeckId)
            Toast.makeText(requireContext(), "Restored starter decks", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showNewDeckDialog() {
        val input = EditText(requireContext()).apply { hint = "Deck name (e.g., Daily Indie)" }
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
            addView(input)
        }
        AlertDialog.Builder(requireContext())
            .setTitle("Create Deck")
            .setView(container)
            .setPositiveButton("RSS Feed Deck") { _, _ ->
                val d = store.createDeck(input.text.toString(), DeckKind.RSS)
                onSelectDeck(d.id)
                dismiss()
            }
            .setNeutralButton("Games/Web Deck") { _, _ ->
                val d = store.createDeck(input.text.toString(), DeckKind.GAMES)
                onSelectDeck(d.id)
                dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showImportDialog() {
        val input = EditText(requireContext()).apply {
            hint = "Paste browsertoc-deck-v1 JSON or OPML XML"
            minLines = 5
            textSize = 12f
        }
        val container = LinearLayout(requireContext()).apply {
            setPadding(44, 24, 44, 8)
            addView(input)
        }
        AlertDialog.Builder(requireContext())
            .setTitle("Import Deck JSON / OPML")
            .setView(container)
            .setPositiveButton("Import") { _, _ ->
                val text = input.text.toString().trim()
                val imported = if (text.startsWith("{")) store.importDeckJson(text) else store.importOpml(text)
                if (imported != null) {
                    Toast.makeText(requireContext(), "Imported ${imported.title} (${imported.sources.size})", Toast.LENGTH_SHORT).show()
                    onSelectDeck(imported.id)
                    dismiss()
                } else {
                    Toast.makeText(requireContext(), "Could not parse Deck JSON or OPML", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
