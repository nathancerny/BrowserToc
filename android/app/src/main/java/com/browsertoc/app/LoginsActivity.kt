package com.browsertoc.app

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.browsertoc.app.data.DeckStore
import com.browsertoc.app.data.SiteAccounts
import com.browsertoc.app.databinding.ActivityLoginsBinding

/**
 * Full-screen App Logins manager listing every unique site/app the user selected.
 * Multiple games on the same domain (e.g. all 10 NYT games) share one login card.
 */
class LoginsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLoginsBinding
    private lateinit var store: DeckStore

    private val loginWebLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val domain = res.data?.getStringExtra(LoginWebViewActivity.EXTRA_DOMAIN)
        if (!domain.isNullOrBlank()) {
            clearedOrUpdatedDomains.add(domain)
            setResult(
                RESULT_OK,
                Intent().putStringArrayListExtra(EXTRA_UPDATED_DOMAINS, ArrayList(clearedOrUpdatedDomains))
            )
        }
        renderSites()
    }

    private val clearedOrUpdatedDomains = linkedSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLoginsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        store = DeckStore(this)

        ViewCompat.setOnApplyWindowInsetsListener(binding.loginsRoot) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.loginsRoot.setPadding(sys.left, sys.top, sys.right, sys.bottom)
            insets
        }

        binding.btnLoginsBack.setOnClickListener { finish() }
        renderSites()
    }

    override fun onResume() {
        super.onResume()
        store.reload()
        renderSites()
    }

    private fun renderSites() {
        val accounts = SiteAccounts.listForSelectedApps(store.decks)
        val container = binding.loginListContainer
        container.removeAllViews()

        if (accounts.isEmpty()) {
            binding.txtLoginsEmpty.visibility = View.VISIBLE
            binding.txtLoginsCountBadge.text = "0 sites"
            return
        }
        binding.txtLoginsEmpty.visibility = View.GONE

        val signedInCount = accounts.count { it.hasCookies }
        binding.txtLoginsCountBadge.text = "$signedInCount / ${accounts.size} signed in"

        val inflater = LayoutInflater.from(this)
        for (acc in accounts) {
            val row = inflater.inflate(R.layout.item_login_site, container, false)
            val nameTv = row.findViewById<TextView>(R.id.txtLoginSiteName)
            val metaTv = row.findViewById<TextView>(R.id.txtLoginSiteMeta)
            val statusTv = row.findViewById<TextView>(R.id.txtLoginStatusPill)
            val loginBtn = row.findViewById<TextView>(R.id.btnLoginAction)
            val logoutBtn = row.findViewById<TextView>(R.id.btnLogoutAction)

            nameTv.text = acc.name
            metaTv.text = if (acc.gameCount > 1) {
                "${acc.domain} • ${acc.gameCount} games share this login"
            } else {
                acc.domain
            }

            if (acc.hasCookies) {
                statusTv.text = "Signed in ✓"
                statusTv.setTextColor(ContextCompat.getColor(this, R.color.bt_emerald_text))
                loginBtn.text = "Manage / Re-login"
                loginBtn.setBackgroundResource(R.drawable.bg_btn_secondary_rounded)
                logoutBtn.visibility = View.VISIBLE
            } else {
                statusTv.text = "Not signed in"
                statusTv.setTextColor(ContextCompat.getColor(this, R.color.bt_text_secondary))
                loginBtn.text = "Sign In"
                loginBtn.setBackgroundResource(R.drawable.bg_btn_primary_rounded)
                logoutBtn.visibility = View.GONE
            }

            loginBtn.setOnClickListener {
                loginWebLauncher.launch(
                    Intent(this, LoginWebViewActivity::class.java)
                        .putExtra(LoginWebViewActivity.EXTRA_SITE_NAME, acc.name)
                        .putExtra(LoginWebViewActivity.EXTRA_DOMAIN, acc.domain)
                        .putExtra(LoginWebViewActivity.EXTRA_LOGIN_URL, acc.loginUrl)
                )
            }

            logoutBtn.setOnClickListener {
                SiteAccounts.clearDomain(acc.domain)
                clearedOrUpdatedDomains.add(acc.domain)
                setResult(
                    RESULT_OK,
                    Intent().putStringArrayListExtra(EXTRA_UPDATED_DOMAINS, ArrayList(clearedOrUpdatedDomains))
                )
                Toast.makeText(this, "Signed out of ${acc.name}", Toast.LENGTH_SHORT).show()
                renderSites()
            }

            container.addView(row)
        }
    }

    companion object {
        const val EXTRA_UPDATED_DOMAINS = "updated_domains"
    }
}
