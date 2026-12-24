package com.sybrow

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/** Blokir iklan berbasis daftar host yang tertanam di kode (tanpa file aset). */
object AdBlock {

    private val HOSTS = setOf(
        "2mdn.net", "33across.com", "a-ads.com", "ad-maven.com", "adcash.com",
        "adcolony.com", "adform.net", "admaven.com", "adnxs.com", "ads.pubmatic.com",
        "ads-twitter.com", "ads.tiktok.com", "ads.yahoo.com", "adsafeprotected.com",
        "adservice.google.com", "adskeeper.com", "adspyglass.com", "adsrvr.org",
        "adsterra.com", "adtng.com", "advertising.com", "amazon-adsystem.com",
        "analytics.tiktok.com", "applovin.com", "bidswitch.net", "bidvertiser.com",
        "bluekai.com", "casalemedia.com", "chartboost.com", "clickadilla.com",
        "clickadu.com", "criteo.com", "criteo.net", "demdex.net", "doubleclick.net",
        "doubleverify.com", "ero-advertising.com", "evadav.com", "everesttech.net",
        "exdynsrv.com", "exoclick.com", "exosrv.com", "google-analytics.com",
        "googleadservices.com", "googlesyndication.com", "googletagmanager.com",
        "googletagservices.com", "gumgum.com", "hilltopads.net", "indexww.com",
        "inmobi.com", "ironsrc.com", "juicyads.com", "krxd.net", "lijit.com",
        "magsrv.com", "media.net", "mgid.com", "monetag.com", "mopub.com",
        "oclasrv.com", "onclickads.net", "openx.net", "outbrain.com",
        "pagead2.googlesyndication.com", "popads.net", "popcash.net", "popmyads.com",
        "propellerads.com", "pubmatic.com", "quantserve.com", "realsrv.com",
        "revcontent.com", "richads.com", "rlcdn.com", "rubiconproject.com",
        "scorecardresearch.com", "serving-sys.com", "sharethrough.com", "smaato.net",
        "smartadserver.com", "sonobi.com", "sovrn.com", "spotxchange.com",
        "springserve.com", "startappservice.com", "supersonicads.com", "taboola.com",
        "teads.tv", "trafficfactory.biz", "trafficjunky.com", "trafficstars.com",
        "triplelift.com", "tsyndicate.com", "vungle.com", "zedo.com"
    )

    fun isAd(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = try {
            Uri.parse(url).host?.lowercase()
        } catch (_: Exception) {
            null
        } ?: return false
        return inSet(host)
    }

    private fun inSet(host: String): Boolean {
        if (HOSTS.contains(host)) return true
        val parts = host.split('.')
        for (i in 1 until parts.size) {
            if (HOSTS.contains(parts.subList(i, parts.size).joinToString("."))) return true
        }
        return false
    }

    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    /** Sembunyikan elemen iklan umum di halaman. */
    const val CSS_JS: String =
        """(function(){try{if(document.getElementById('__abcss'))return;var s=document.createElement('style');s.id='__abcss';s.textContent='ins.adsbygoogle,.adsbygoogle,[id^="google_ads"],[id^="div-gpt-ad"],[data-ad-slot],[data-google-query-id],iframe[src*="doubleclick"],iframe[src*="googlesyndication"],iframe[src*="popads"],iframe[src*="/ads/"],[id*="popunder"],[class*="popunder"],[id*="adbanner"],[class*="adbanner"],[id*="ad-banner"],[class*="ad-banner"],.ad-slot,.ad-container,.advert,.advertisement{display:none!important}';(document.head||document.documentElement).appendChild(s);}catch(e){}})();"""

    /** Lewati iklan YouTube: kosongkan adPlacements, klik Skip, majukan ke akhir. */
    const val YT_JS: String =
        """(function(){try{if(location.hostname.indexOf('youtube.com')<0||window.__ytab2)return;window.__ytab2=1;var weMuted=false;function strip(o){try{if(o&&typeof o==='object'){if(o.adPlacements)o.adPlacements=[];if(o.playerAds)o.playerAds=[];if(o.adSlots)o.adSlots=[];var r=o.playerResponse;if(r&&typeof r==='object'){if(r.adPlacements)r.adPlacements=[];if(r.playerAds)r.playerAds=[];if(r.adSlots)r.adSlots=[];}}}catch(e){}return o;}var jp=JSON.parse;JSON.parse=function(){return strip(jp.apply(this,arguments));};function css(){if(document.getElementById('__ytcss'))return;var s=document.createElement('style');s.id='__ytcss';s.textContent='.ytp-ad-module,.ytp-ad-overlay-container,.ytp-ad-image-overlay,.ytp-ad-text-overlay,ytd-ad-slot-renderer,ytd-display-ad-renderer,ytd-promoted-sparkles-web-renderer,ytd-in-feed-ad-layout-renderer,ytd-banner-promo-renderer,ytd-display-ads-renderer,#masthead-ad,ytm-promoted-sparkles-web-renderer,ytm-companion-ad-renderer,ad-slot-renderer,ytm-promoted-video-renderer{display:none!important}';(document.head||document.documentElement).appendChild(s);}function tick(){css();var p=document.querySelector('.html5-video-player');var v=document.querySelector('video.html5-main-video')||document.querySelector('video');if(!p||!v)return;if(p.classList.contains('ad-showing')||p.classList.contains('ad-interrupting')){var b=document.querySelector('.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button,.ytp-ad-skip-button-container button');if(b)b.click();if(!v.muted){v.muted=true;weMuted=true;}try{v.playbackRate=16;}catch(e){}if(isFinite(v.duration)&&v.duration>0&&v.currentTime<v.duration-0.2){try{v.currentTime=v.duration;}catch(e){}}}else{if(v.playbackRate===16)v.playbackRate=1;if(weMuted){v.muted=false;weMuted=false;}}}setInterval(tick,100);['playing','loadeddata','durationchange','timeupdate'].forEach(function(n){document.addEventListener(n,tick,true);});tick();}catch(e){}})();"""
}
