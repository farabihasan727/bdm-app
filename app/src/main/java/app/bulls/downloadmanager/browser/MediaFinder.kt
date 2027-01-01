package app.bulls.downloadmanager.browser

import app.bulls.downloadmanager.data.SettingsStore
import app.bulls.downloadmanager.download.HttpSource
import app.bulls.downloadmanager.extractor.SubtitleLanguage
import app.bulls.downloadmanager.extractor.SubtitleText
import app.bulls.downloadmanager.extractor.SubtitleTrack
import app.bulls.downloadmanager.extractor.YtDlp
import app.bulls.downloadmanager.extractor.friendlyError
import app.bulls.downloadmanager.util.ErrorLog
import app.bulls.downloadmanager.util.FileNames
import app.bulls.downloadmanager.util.hostOf
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** What a request needs so the server treats it like the page's own player. */
class PageIdentity(val userAgent: String, val cookies: (String) -> String?)

/** Finds everything that can be downloaded on a page while it plays. All functions run on the main thread. */
class MediaFinder(
    private val probe: MediaProbe,
    private val ytDlp: YtDlp,
    private val settings: SettingsStore,
    private val subtitles: SubtitleCache,
    /** False while data or battery is being saved. Then nothing is read before the user asks. */
    private val mayPrepare: () -> Boolean = { true },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val probing = Semaphore(4)
    private val found = FoundPages()

    /** Forgets the last page and, on sites like YouTube, starts reading the new one straight away. */
    fun onPageChanged(tab: BrowserTab, identity: PageIdentity) {
        val isSame = tab.pageSearch !is PageSearch.Failed && tab.searchedName.isNotEmpty() && tab.searchedName == PageReading.nameOf(TranslateProxy.original(tab.url))
        tab.pageNumber++
        tab.media.clear()
        tab.subtitles.clear()
        tab.seenSubtitles.clear()
        tab.subtitleNames.clear()
        tab.seenMedia.clear()
        tab.streamParts.clear()
        tab.hints.clear()
        tab.skipped.clear()
        tab.playingQuality = 0
        // YouTube changes the address while the same video goes on. What was found then still counts.
        if (isSame) return
        tab.searchJob?.cancel()
        tab.searchedName = ""
        tab.pageSearch = PageSearch.Idle
        // Unpacking and starting the reader takes a moment the first time, so that is done before it is needed.
        if (MediaDetector.isLinkSite(tab.url) && mayPrepare()) scope.launch { ytDlp.warmUp() }
        prepare(tab, identity, PageReading.Cause.OPENED)
    }

    fun onClosed(tab: BrowserTab) {
        tab.pageNumber++
        tab.searchJob?.cancel()
    }

    fun onMessage(tab: BrowserTab, message: PageMessage, identity: PageIdentity) {
        val referer = refererFor(message.frameUrl.ifEmpty { tab.url }, message.url)
        when (message.type) {
            "file" -> addCandidate(
                tab, message.url, MediaDetector.kindOf(message.url) ?: MediaKind.VIDEO,
                referer, MediaHint(message.quality.takeIf { it > 0 } ?: qualityFromLabel(message.label), message.title, message.group),
                identity, fromPlayer = true,
            )
            "track" -> addSubtitle(tab, message.url, message.label, message.title, message.group, referer, identity)
            // A link next to the videos. It is read only when it is chosen, because a folder can hold hundreds.
            "subfile" -> if (tab.subtitles.size < MAX_SUBTITLES && tab.seenSubtitles.add(message.url)) {
                val name = FileNames.fromUrl(message.url)
                tab.subtitles.add(SubtitleTrack(SubtitleLanguage.guess("", "", name, ""), name, url = message.url, referer = tab.url, isLinked = true))
            }
            "embed" -> addEmbed(tab, message)
            "skip" -> {
                // A silent looping clip that only decorates the page.
                val key = keyOf(MediaDetector.wholeFileUrl(message.url))
                tab.seenMedia.add(key)
                tab.skipped.add(key)
                tab.media.removeAll { it.key == key }
            }
            "stream" -> addCandidate(tab, message.url, MediaKind.STREAM, referer, MediaHint(), identity)
            "playing" -> {
                if (message.quality > 0) tab.playingQuality = message.quality
                prepare(tab, identity, PageReading.Cause.PLAYING)
            }
        }
    }

    /**
     * Takes a subtitle file that a player loaded, wherever the page got it from. The text is read now and kept, because
     * such links often work only once or for a short time.
     */
    fun addSubtitle(tab: BrowserTab, address: String, code: String, label: String, group: String, referer: String, identity: PageIdentity) {
        val url = TranslateProxy.original(address)
        if (!url.startsWith("http") || tab.subtitles.size >= MAX_SUBTITLES || tab.seenSubtitles.size > 200) return
        if (!tab.seenSubtitles.add(url)) {
            // The request itself can be seen before the page tells the name.
            val index = tab.subtitles.indexOfFirst { it.url == url }
            if (index >= 0 && (label.isNotEmpty() || code.isNotEmpty())) tab.subtitles[index] = named(tab.subtitles[index].copy(group = group), code, label, url)
            else if (label.isNotEmpty() || code.isNotEmpty()) tab.subtitleNames[url] = Triple(code, label, group)
            return
        }
        val page = tab.pageNumber
        scope.launch {
            val text = try {
                probing.withPermit { probe.readText(HttpSource(url, headersFor(url, referer, identity))) }
            } catch (_: IOException) {
                tab.seenSubtitles.remove(url) // The player may ask again.
                return@launch
            } catch (_: IllegalArgumentException) {
                return@launch
            }
            if (page != tab.pageNumber || !SubtitleText.isReadable(text)) return@launch
            subtitles.put(url, text)
            val (knownCode, knownLabel, knownGroup) = tab.subtitleNames.remove(url) ?: Triple(code, label, group)
            val track = named(SubtitleTrack("", "", url = url, referer = referer, group = knownGroup), knownCode, knownLabel, url)
            val repeated = tab.subtitles.count { it.name == track.name || it.name.startsWith("${track.name} (") }
            tab.subtitles.add(if (repeated > 0) track.copy(name = "${track.name} (${repeated + 1})") else track)
        }
    }

    private fun named(track: SubtitleTrack, code: String, label: String, url: String): SubtitleTrack {
        val language = SubtitleLanguage.guess(code, label, FileNames.fromUrl(url), subtitles.get(url).orEmpty())
        return track.copy(code = language, name = label.ifBlank { SubtitleLanguage.nameOf(language) })
    }

    private fun qualityFromLabel(label: String): Int =
        MediaDetector.qualityOf(label).takeIf { it > 0 } ?: label.trim().toIntOrNull()?.takeIf { it in 144..4320 } ?: 0

    /** Checks an address with the server and lists it when it really is video or audio. */
    fun addCandidate(
        tab: BrowserTab,
        address: String,
        kind: MediaKind?,
        referer: String,
        hint: MediaHint,
        identity: PageIdentity,
        fromPlayer: Boolean = false,
    ) {
        if (!address.startsWith("http") || tab.media.size >= 60 || tab.seenMedia.size > 500) return
        // These sites split sound and picture. Only a file their player opens directly is complete.
        if (MediaDetector.isLinkSite(tab.url) && !fromPlayer) return
        val url = MediaDetector.wholeFileUrl(TranslateProxy.original(address))
        val key = keyOf(url)
        remember(tab, key, hint)
        if (!tab.seenMedia.add(key)) return
        val page = tab.pageNumber
        val headers = headersFor(url, referer, identity)
        scope.launch {
            val result = probing.withPermit { probe.check(HttpSource(url, headers), kind) }
            if (page != tab.pageNumber || result is ProbeResult.NotMedia || url in tab.streamParts || key in tab.skipped) return@launch
            if (result is ProbeResult.Failed) {
                ErrorLog.add("Checking media on ${hostOf(url)}", result.error, tab.incognito)
            }
            if (result is ProbeResult.Stream) {
                val inner = result.variants.flatMap { listOfNotNull(it.url, it.audioUrl) } + result.subtitles.mapNotNull { it.url }
                tab.streamParts += inner
                tab.media.removeAll { it.url in inner }
            }
            val known = tab.hints[key] ?: MediaHint()
            val quality = known.quality.takeIf { it > 0 } ?: MediaDetector.qualityOf(url)
            tab.media.add(FoundMedia(url, key, MediaDetector.nameOf(url), quality, referer, result, known.title, known.group))
        }
    }

    /** The same file often comes with a different query each time, so named files are compared without it. */
    private fun keyOf(url: String) = if (MediaDetector.kindOf(url) != null) url.substringBefore('?') else url

    /** Adds what the page just said about an address, also when the file is already in the list. */
    private fun remember(tab: BrowserTab, key: String, hint: MediaHint) {
        val old = tab.hints[key] ?: MediaHint()
        val merged = MediaHint(
            if (hint.quality > 0) hint.quality else old.quality, hint.title.ifEmpty { old.title }, hint.group.ifEmpty { old.group },
        )
        if (merged == old) return
        tab.hints[key] = merged
        val index = tab.media.indexOfFirst { it.key == key }
        if (index < 0) return
        val media = tab.media[index]
        tab.media[index] = media.copy(quality = if (merged.quality > 0) merged.quality else media.quality, title = merged.title, group = merged.group)
    }

    private fun addEmbed(tab: BrowserTab, message: PageMessage) {
        val page = MediaDetector.pageOfEmbed(message.url) ?: return
        if (tab.media.size >= 60 || MediaDetector.isLinkSite(tab.url) || !tab.seenMedia.add(page)) return
        tab.media.add(FoundMedia(page, page, "video.mp4", 0, tab.url, ProbeResult.Embed, message.title))
    }

    /** Reads the page link without being asked, if that is the right moment for it. */
    private fun prepare(tab: BrowserTab, identity: PageIdentity, cause: PageReading.Cause) {
        val url = TranslateProxy.original(tab.url)
        // A page that could not be read when it opened gets a second chance when its video plays.
        val hasFailed = tab.pageSearch is PageSearch.Failed && !tab.searchedWhilePlaying
        val isRead = tab.searchedName == PageReading.nameOf(url) && !hasFailed
        // The player says "playing" again after every pause. That must not start the waiting anew.
        if (isRead || (cause == PageReading.Cause.PLAYING && tab.waitsForPlayer)) return
        val page = tab.pageNumber
        if (cause == PageReading.Cause.PLAYING) tab.waitsForPlayer = true
        scope.launch {
            try {
                when (PageReading.momentFor(cause, url, isRead, settings.flow.first().autoQualities, mayPrepare())) {
                    PageReading.Moment.NEVER -> return@launch
                    PageReading.Moment.NOW -> Unit
                    PageReading.Moment.SOON -> delay(SOON)
                    PageReading.Moment.IF_NOTHING_IS_FOUND -> {
                        delay(PATIENCE)
                        if (tab.media.isNotEmpty()) return@launch
                    }
                }
                if (page != tab.pageNumber || tab.pageSearch == PageSearch.Loading || tab.pageSearch is PageSearch.Found) return@launch
                tab.searchedWhilePlaying = cause == PageReading.Cause.PLAYING
                searchPage(tab, identity)
            } finally {
                if (cause == PageReading.Cause.PLAYING) tab.waitsForPlayer = false
            }
        }
    }

    /** Reads every quality from the page link with yt-dlp. */
    fun searchPage(tab: BrowserTab, identity: PageIdentity) {
        val url = TranslateProxy.original(tab.url)
        if (url.isEmpty()) return
        val name = PageReading.nameOf(url)
        tab.searchedName = name
        tab.searchJob?.cancel()
        found.get(name, tab.incognito)?.let {
            tab.pageSearch = it
            return
        }
        tab.pageSearch = PageSearch.Loading
        tab.searchJob = scope.launch {
            tab.pageSearch = try {
                PageSearch.Found(ytDlp.fetch(url, linkCookies(url, identity), identity.userAgent, "tab-${tab.id}")).also { found.put(name, tab.incognito, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorLog.add("Reading ${if (tab.incognito) hostOf(url) else url}", e, tab.incognito)
                PageSearch.Failed(friendlyError(e.message))
            }
        }
    }

    /** Browsers send only the site name, not the full page address, to another site. */
    private fun refererFor(page: String, target: String): String =
        if (hostOf(page) == hostOf(target) || !page.startsWith("http")) page else page.substringBefore("://") + "://" + page.substringAfter("://").substringBefore('/') + "/"

    /** YouTube treats a signed-in downloader more strictly, so its cookies stay in the browser. */
    fun linkCookies(url: String, identity: PageIdentity): String? = if ("youtu" in hostOf(url)) null else identity.cookies(url)

    private fun headersFor(url: String, referer: String, identity: PageIdentity) = buildMap {
        put("User-Agent", identity.userAgent)
        if (referer.isNotEmpty()) put("Referer", referer)
        identity.cookies(url)?.let { put("Cookie", it) }
    }

    private companion object {
        const val MAX_SUBTITLES = 60

        /** Skips pages that are only passed through. */
        const val SOON = 300L

        /** How long a player may take to show its file, before the page link is read instead. */
        const val PATIENCE = 2_500L
    }
}
