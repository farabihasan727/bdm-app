package app.bulls.downloadmanager.reader

import androidx.compose.runtime.Immutable

enum class ReaderTheme(val label: String, val paper: Long, val ink: Long, val quiet: Long, val line: Long, val link: Long) {
    LIGHT("Light", 0xFFFFFFFF, 0xFF1B1B1B, 0xFF5F5B57, 0xFFDEDAD6, 0xFFA34400),
    SEPIA("Sepia", 0xFFF5ECD7, 0xFF43341F, 0xFF6E5B41, 0xFFD9CBAE, 0xFF8F3B00),
    DARK("Dark", 0xFF1E1E1E, 0xFFDEDBD7, 0xFFA8A39D, 0xFF3D3A37, 0xFFFF9A4D),
    AMOLED("AMOLED", 0xFF000000, 0xFFC9C6C2, 0xFF96918B, 0xFF2E2C2A, 0xFFFF9A4D),
}

/** The phone's own fonts. The names of the Bangla ones come first, so its joined letters never come from a font without them. */
enum class ReaderFont(val label: String, val family: String) {
    SANS("Sans-serif", "Roboto,'Noto Sans','Noto Sans Bengali',sans-serif"),
    SERIF("Serif", "'Noto Serif','Noto Serif Bengali',serif"),
    BANGLA("বাংলা", "'Noto Sans Bengali','Noto Sans Bengali UI','Noto Serif Bengali',system-ui,sans-serif"),
}

enum class ReaderSpacing(val label: String, val line: Float, val side: Int, val gap: Float) {
    COMPACT("Compact", 1.45f, 14, 0.75f),
    COMFORTABLE("Comfortable", 1.7f, 20, 1.1f),
    SPACIOUS("Spacious", 1.95f, 30, 1.5f),
}

/** How the user wants to read. */
@Immutable
data class ReaderLook(
    /** Null follows the app: light or dark. */
    val theme: ReaderTheme? = null,
    val font: ReaderFont = ReaderFont.SANS,
    /** In sp. Android's own text size comes on top, as everywhere. */
    val size: Int = 18,
    val spacing: ReaderSpacing = ReaderSpacing.COMFORTABLE,
    val speed: Float = 1f,
) {
    fun themeFor(isDark: Boolean): ReaderTheme = theme ?: if (isDark) ReaderTheme.DARK else ReaderTheme.LIGHT

    companion object {
        const val SMALLEST = 14
        const val LARGEST = 28
        val speeds = listOf(0.8f, 1f, 1.25f, 1.5f)
    }
}

/** Writes the page that shows an [Article]. Everything the user can change is a CSS variable. */
object ReaderHtml {
    fun variables(look: ReaderLook, isDark: Boolean): String {
        val theme = look.themeFor(isDark)
        return "--paper:${hex(theme.paper)};--ink:${hex(theme.ink)};--quiet:${hex(theme.quiet)};--line:${hex(theme.line)};--link:${hex(theme.link)};" +
            "--font:${look.font.family};--size:${look.size}px;--height:${look.spacing.line};--side:${look.spacing.side}px;--gap:${look.spacing.gap}em;" +
            "color-scheme:${if (theme == ReaderTheme.DARK || theme == ReaderTheme.AMOLED) "dark" else "light"}"
    }

    /**
     * Changes the look of the open article, and keeps the line at the top of the screen where it is. Answers 1. Chrome tries
     * to hold the place as well, so its part is switched off, or the text would move twice.
     */
    fun change(variables: String): String =
        "(function(){var d=document.documentElement,e=null,y=8,r,p;" +
            // The first paragraph from the top. Between two of them there is only the box around both.
            "if(scrollY>4)for(;y<200;y+=12){e=document.elementFromPoint(innerWidth/2,y);if(e&&!/^(HTML|BODY|MAIN|DIV|SECTION|ARTICLE|FIGURE|UL|OL|DL)$/.test(e.nodeName))break;e=null}" +
            "if(e){r=e.getBoundingClientRect();p=r.height?(y-r.top)/r.height:0}" +
            "d.setAttribute('style',\"$variables;overflow-anchor:none\");" +
            "if(e){r=e.getBoundingClientRect();scrollBy(0,r.top+p*r.height-y)}return 1})()"

    fun page(article: Article, variables: String): String {
        val language = article.language.ifEmpty { null }?.let { " lang=\"$it\"" }.orEmpty()
        val names = listOf(article.site, article.author).filter { it.isNotEmpty() }.joinToString(" · ") { "<bdi>${Entities.escape(it)}</bdi>" }
        val time = "${article.minutes} min read"
        return "<!DOCTYPE html><html dir=\"${if (article.isRightToLeft) "rtl" else "ltr"}\"$language style=\"${Entities.escape(variables)}\"><head><meta charset=\"utf-8\">" +
            // The second lock, should anything ever slip through the first one.
            "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; img-src http: https: data:; style-src 'unsafe-inline'\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>${Entities.escape(article.title)}</title><style>$STYLE</style></head>" +
            "<body><main><header><h1 dir=\"auto\">${Entities.escape(article.title)}</h1><p class=\"bdm-names\">$names</p><p class=\"bdm-time\" dir=\"ltr\">$time</p></header>" +
            "${article.html}</main></body></html>"
    }

    private fun hex(color: Long) = "#%06x".format(color and 0xFFFFFF)

    private const val STYLE =
        "html{background:var(--paper);color:var(--ink);-webkit-text-size-adjust:100%}" +
            "body{margin:0;font-family:var(--font);font-size:var(--size);line-height:var(--height);overflow-wrap:anywhere;-webkit-tap-highlight-color:transparent}" +
            // Bangla has signs above and below the line, which need a little more room.
            "body:lang(bn){line-height:calc(var(--height) + .1)}" +
            "main{max-width:40em;margin:0 auto;padding:1.4em var(--side) 11em}" +
            "header{border-bottom:1px solid var(--line);margin-bottom:1.4em;padding-bottom:1em}" +
            "h1{font-size:1.55em;line-height:1.3;margin:0 0 .5em}" +
            ".bdm-names,.bdm-time{margin:0;font-size:.82em;line-height:1.5;color:var(--quiet)}" +
            "h2,h3,h4,h5,h6{line-height:1.35;margin:1.5em 0 .5em;font-size:1.05em}h2{font-size:1.3em}h3{font-size:1.15em}" +
            "h1:lang(bn),h2:lang(bn),h3:lang(bn),h4:lang(bn){line-height:1.45}" +
            "p,ul,ol,dl,pre,table,figure,blockquote{margin:0 0 var(--gap)}" +
            "ul,ol{padding-inline-start:1.4em}li{margin-bottom:.35em}dd{margin-inline-start:1.2em}" +
            "a{color:var(--link);text-underline-offset:.18em;text-decoration-thickness:1px}" +
            "img{max-width:100%;height:auto;border-radius:4px}" +
            "figure img,p>img:only-child{display:block;margin:0 auto}" +
            "figcaption,caption,small{font-size:.82em;line-height:1.5;color:var(--quiet)}figcaption{margin-top:.5em}" +
            "blockquote{border-inline-start:3px solid var(--link);padding-inline-start:1em;color:var(--quiet)}" +
            "pre{overflow-x:auto;border:1px solid var(--line);border-radius:4px;padding:.8em;font-size:.82em;line-height:1.5;overflow-wrap:normal;direction:ltr;text-align:left}" +
            "code,kbd,samp{font-family:monospace;font-size:.92em}" +
            "table{display:block;overflow-x:auto;border-collapse:collapse;font-size:.88em;overflow-wrap:normal}" +
            "td,th{border:1px solid var(--line);padding:.4em .6em;text-align:start;vertical-align:top}" +
            "hr{border:0;border-top:1px solid var(--line);margin:1.6em 0}" +
            "sub,sup{line-height:0}mark{background:var(--line);color:inherit}"
}
