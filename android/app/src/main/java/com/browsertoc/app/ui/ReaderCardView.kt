package com.browsertoc.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.text.format.DateUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.browsertoc.app.R
import com.browsertoc.app.data.FeedArticle
import com.browsertoc.app.data.ReaderFontSize
import com.browsertoc.app.data.ReaderTheme
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Clean native Reader Mode card for RSS/Atom/JSON Feed articles.
 * Zero popups, zero cookie banners, instant swipe transitions!
 */
class ReaderCardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    var onOpenLiveWeb: ((FeedArticle) -> Unit)? = null
    var onToggleBookmark: ((FeedArticle) -> Unit)? = null
    var onToggleDone: ((FeedArticle) -> Unit)? = null
    var onNextArticle: (() -> Unit)? = null
    var onShare: ((FeedArticle) -> Unit)? = null

    private val scrollView = ScrollView(context)
    private val contentLayout = LinearLayout(context)
    private val sourcePill = TextView(context)
    private val metaText = TextView(context)
    private val titleView = TextView(context)
    private val heroImage = ImageView(context)
    private val bodyView = TextView(context)
    private val btnLiveWeb = TextView(context)
    private val btnBookmark = TextView(context)
    private val btnDone = TextView(context)
    private val btnNext = TextView(context)

    private var currentArticle: FeedArticle? = null
    private var loadedImageUrl: String? = null

    init {
        contentLayout.orientation = LinearLayout.VERTICAL
        contentLayout.setPadding(dp(22), dp(22), dp(22), dp(96))

        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14))
        }
        sourcePill.apply {
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = ContextCompat.getDrawable(context, R.drawable.bg_chip_active)
            setTextColor(ContextCompat.getColor(context, R.color.bt_text_primary))
        }
        metaText.apply {
            textSize = 11.5f
            setPadding(dp(10), 0, 0, 0)
        }
        topRow.addView(sourcePill)
        topRow.addView(metaText)

        titleView.apply {
            typeface = Typeface.create("serif", Typeface.BOLD)
            setLineSpacing(dp(3).toFloat(), 1.08f)
            setPadding(0, 0, 0, dp(16))
        }

        heroImage.apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
            clipToOutline = true
            background = ContextCompat.getDrawable(context, R.drawable.bg_card)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(210)
            ).apply {
                bottomMargin = dp(18)
            }
        }

        bodyView.apply {
            setLineSpacing(dp(6).toFloat(), 1.25f)
            setPadding(0, 0, 0, dp(24))
        }

        // Action row
        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(10))
        }
        btnLiveWeb.apply {
            text = "Open Live Web"
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = ContextCompat.getDrawable(context, R.drawable.bg_btn_primary_rounded)
            setTextColor(ContextCompat.getColor(context, R.color.bt_text_primary))
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1.3f).apply { marginEnd = dp(8) }
            setOnClickListener { currentArticle?.let { onOpenLiveWeb?.invoke(it) } }
        }
        btnBookmark.apply {
            text = "Save"
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = ContextCompat.getDrawable(context, R.drawable.bg_btn_secondary_rounded)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 0.9f).apply { marginEnd = dp(8) }
            setOnClickListener { currentArticle?.let { onToggleBookmark?.invoke(it) } }
        }
        btnDone.apply {
            text = "Read"
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = ContextCompat.getDrawable(context, R.drawable.bg_btn_secondary_rounded)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 0.9f)
            setOnClickListener { currentArticle?.let { onToggleDone?.invoke(it) } }
        }
        actionRow.addView(btnLiveWeb)
        actionRow.addView(btnBookmark)
        actionRow.addView(btnDone)

        btnNext.apply {
            text = "Next Story ↓"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = ContextCompat.getDrawable(context, R.drawable.bg_btn_secondary_rounded)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(42)
            )
            setOnClickListener { onNextArticle?.invoke() }
        }

        contentLayout.addView(topRow)
        contentLayout.addView(titleView)
        contentLayout.addView(heroImage)
        contentLayout.addView(bodyView)
        contentLayout.addView(actionRow)
        contentLayout.addView(btnNext)

        scrollView.addView(contentLayout)
        scrollView.isVerticalScrollBarEnabled = false
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun bind(
        article: FeedArticle,
        theme: ReaderTheme,
        fontSize: ReaderFontSize,
        isDone: Boolean,
        isBookmarked: Boolean,
        swipeDownNext: Boolean
    ) {
        currentArticle = article
        sourcePill.text = article.sourceTitle
        val relTime = if (article.publishedAtMs > 0L) {
            DateUtils.getRelativeTimeSpanString(article.publishedAtMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
        } else "Recent"
        metaText.text = "$relTime  •  ${article.readMinutes} min read"
        titleView.text = article.title
        bodyView.text = if (article.summary.isBlank()) {
            "Tap \"Open Live Web\" below to view the full post or comic."
        } else {
            article.summary
        }

        btnBookmark.text = if (isBookmarked) "✓ Saved" else "Save"
        btnDone.text = if (isDone) "✓ Read" else "Mark Read"
        btnDone.background = ContextCompat.getDrawable(
            context,
            if (isDone) R.drawable.bg_btn_done else R.drawable.bg_btn_secondary_rounded
        )
        btnNext.text = if (swipeDownNext) "Next Story ↓" else "Next Story ↑"

        applyStyle(theme, fontSize, isDone)
        scrollView.scrollTo(0, 0)

        val imgUrl = article.imageUrl
        if (imgUrl.isNullOrBlank()) {
            heroImage.visibility = View.GONE
            loadedImageUrl = null
        } else if (imgUrl != loadedImageUrl) {
            loadedImageUrl = imgUrl
            heroImage.setImageDrawable(null)
            heroImage.visibility = View.GONE
            IMAGE_EXECUTOR.execute {
                val bmp = fetchBitmap(imgUrl)
                post {
                    if (loadedImageUrl == imgUrl && bmp != null) {
                        heroImage.setImageBitmap(bmp)
                        heroImage.visibility = View.VISIBLE
                    }
                }
            }
        }
    }

    private fun applyStyle(theme: ReaderTheme, fontSize: ReaderFontSize, isDone: Boolean) {
        val (bgColor, textColor, mutedColor) = when (theme) {
            ReaderTheme.DARK -> Triple(
                ContextCompat.getColor(context, R.color.bt_bg),
                ContextCompat.getColor(context, R.color.bt_text_primary),
                ContextCompat.getColor(context, R.color.bt_text_secondary)
            )
            ReaderTheme.LIGHT -> Triple(
                ContextCompat.getColor(context, R.color.bt_reader_light_bg),
                ContextCompat.getColor(context, R.color.bt_reader_light_text),
                ContextCompat.getColor(context, R.color.bt_reader_light_muted)
            )
            ReaderTheme.SEPIA -> Triple(
                ContextCompat.getColor(context, R.color.bt_reader_sepia_bg),
                ContextCompat.getColor(context, R.color.bt_reader_sepia_text),
                ContextCompat.getColor(context, R.color.bt_reader_sepia_muted)
            )
        }

        setBackgroundColor(bgColor)
        titleView.setTextColor(textColor)
        bodyView.setTextColor(textColor)
        metaText.setTextColor(mutedColor)
        btnBookmark.setTextColor(if (theme == ReaderTheme.DARK) textColor else ContextCompat.getColor(context, R.color.bt_text_primary))
        btnNext.setTextColor(if (theme == ReaderTheme.DARK) textColor else ContextCompat.getColor(context, R.color.bt_text_primary))
        btnDone.setTextColor(
            if (isDone) ContextCompat.getColor(context, R.color.bt_emerald_text)
            else ContextCompat.getColor(context, R.color.bt_text_primary)
        )
        // Ensure secondary pill buttons always have crisp dark backing on light/sepia themes
        val darkPillBg = if (theme == ReaderTheme.DARK) R.drawable.bg_btn_secondary_rounded else R.drawable.bg_btn_primary_rounded
        btnBookmark.setBackgroundResource(darkPillBg)
        btnNext.setBackgroundResource(darkPillBg)
        if (!isDone) btnDone.setBackgroundResource(darkPillBg)

        val (titleSp, bodySp) = when (fontSize) {
            ReaderFontSize.SMALL -> 22f to 15f
            ReaderFontSize.MEDIUM -> 25f to 16.5f
            ReaderFontSize.LARGE -> 29f to 18.5f
        }
        titleView.textSize = titleSp
        bodyView.textSize = bodySp
    }

    private fun fetchBitmap(urlStr: String): Bitmap? {
        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 7000
                setRequestProperty("User-Agent", "BrowserToc/1.0")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { BitmapFactory.decodeStream(it) }
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private val IMAGE_EXECUTOR = Executors.newFixedThreadPool(2)
    }
}
