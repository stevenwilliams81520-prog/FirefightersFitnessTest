package com.stevenwilliams.firefightersfitnesstest

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Asks for ad consent (required in the UK and EU), starts AdMob, and shows an
 * adaptive banner that stays hidden until an ad has actually loaded.
 */
class Ads(private val activity: Activity, private val container: FrameLayout) {
    private val consent: ConsentInformation = UserMessagingPlatform.getConsentInformation(activity)
    private val handler = Handler(Looper.getMainLooper())
    private var adView: AdView? = null
    private var failures = 0
    private var wanted = false
    var onPrivacyOptionsChanged: (() -> Unit)? = null

    val privacyOptionsRequired: Boolean
        get() = consent.privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    fun prepare() {
        consent.requestConsentInfoUpdate(
            activity,
            ConsentRequestParameters.Builder().build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { _ ->
                    onPrivacyOptionsChanged?.invoke()
                    startIfAllowed()
                }
            },
            { _ -> startIfAllowed() }
        )
        // Consent given in an earlier session lets ads start straight away.
        startIfAllowed()
    }

    fun showPrivacyOptions() {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { _ -> }
    }

    private fun startIfAllowed() {
        if (!consent.canRequestAds()) return
        if (started.compareAndSet(false, true)) {
            Thread { MobileAds.initialize(activity.applicationContext) {} }.start()
        }
        if (wanted) load()
    }

    /** Show or hide the banner (hidden while stepping and once ads are removed). */
    fun setVisible(show: Boolean) {
        wanted = show
        if (!show) {
            container.visibility = View.GONE
            return
        }
        container.visibility = View.VISIBLE
        collapse(adView?.tag != "loaded")
        if (adView == null) load()
    }

    /** Until an ad arrives the banner area is 1 pixel high, so there's no empty strip. */
    private fun collapse(hidden: Boolean) {
        val lp = container.layoutParams ?: return
        val h = if (hidden) 1 else android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        if (lp.height != h) { lp.height = h; container.layoutParams = lp }
        container.alpha = if (hidden) 0f else 1f
    }

    private fun load() {
        if (!consent.canRequestAds() || !wanted) return
        val view = adView ?: AdView(activity).also { v ->
            val metrics = activity.resources.displayMetrics
            val widthDp = (metrics.widthPixels / metrics.density).toInt()
            v.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, widthDp))
            v.adUnitId = BuildConfig.ADMOB_BANNER_ID
            v.adListener = object : AdListener() {
                override fun onAdLoaded() {
                    failures = 0
                    v.tag = "loaded"
                    if (wanted) collapse(false)
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    failures++
                    // Retry after 30 s, 60 s, then every 2 minutes.
                    val delay = when (failures) { 1 -> 30_000L; 2 -> 60_000L; else -> 120_000L }
                    handler.postDelayed({ if (wanted) v.loadAd(AdRequest.Builder().build()) }, delay)
                }
            }
            container.removeAllViews()
            container.addView(v)
            adView = v
        }
        if (view.tag != "loaded") view.loadAd(AdRequest.Builder().build())
    }

    fun pause() { adView?.pause() }
    fun resume() { adView?.resume() }
    fun destroy() {
        handler.removeCallbacksAndMessages(null)
        adView?.destroy()
        adView = null
    }

    companion object {
        private val started = AtomicBoolean(false)
    }
}
