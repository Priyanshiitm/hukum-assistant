package `in`.hukum.assistant

/** Everything the assistant can be asked to do. */
sealed class Command {
    data class OpenApp(val name: String) : Command()
    data class Call(val who: String) : Command()
    data class Message(val who: String, val text: String, val whatsapp: Boolean) : Command()
    data class Alarm(val hour: Int, val minute: Int, val meridiemKnown: Boolean) : Command()
    data class Timer(val seconds: Int) : Command()
    data class Torch(val on: Boolean) : Command()
    data class Volume(val change: VolumeChange, val percent: Int = 0) : Command()
    data class Media(val key: MediaKey) : Command()
    data class Play(val query: String, val spotify: Boolean) : Command()
    data class Navigate(val place: String) : Command()
    data class Search(val query: String, val site: Site) : Command()
    data class OpenSettings(val page: Page) : Command()
    data class Camera(val video: Boolean) : Command()
    data class Tell(val what: Fact) : Command()
    data class CalendarEvent(val title: String) : Command()
    object Help : Command()
    data class Unknown(val text: String) : Command()

    /** True when running this leaves our screen, so only one can run per request. */
    val leavesApp: Boolean
        get() = when (this) {
            is Torch, is Volume, is Media, is Tell, is Alarm, is Timer, Help, is Unknown -> false
            else -> true
        }
}

enum class VolumeChange { UP, DOWN, MAX, MUTE, SET }
enum class MediaKey { PLAY, PAUSE, NEXT, PREVIOUS }
enum class Site { WEB, YOUTUBE, DRIVE, MAPS, PLAY_STORE, AMAZON, FLIPKART }
enum class Page { WIFI, BLUETOOTH, HOTSPOT, MOBILE_DATA, AIRPLANE, LOCATION, DISPLAY, BATTERY, SOUND, MAIN }
enum class Fact { TIME, DATE, BATTERY }

/** Turns spoken English or Hinglish (Latin letters) into commands. Pure Kotlin, so it is unit tested. */
object Parser {

    private const val DO = "(?:karo|kar do|kardo|karna|kar|lagao|laga do|lagana|bhejo|bhej do|bhejna)"
    private val joiner = Regex("\\s+(?:and then|and|then|aur phir|aur fir|aur|phir)\\s+")
    private val fillers = Regex(
        "^(?:hey |hi |ok |okay )?(?:hukum )?(?:please |zara |jara |can you |could you |will you |mere liye |i want to |i want you to )*"
    )
    private val offWord = Regex("\\b(off|band|bandh|bujha|bujhao|disable|stop)\\b")

    fun clean(raw: String): String =
        raw.lowercase()
            .replace(Regex("([ap])\\.\\s?m\\b\\.?"), "$1m")
            .replace(Regex("[,!?\"]|\\.(?!\\d)"), " ")
            .replace(Regex("\\s+"), " ").trim()
            .replace(fillers, "")
            .removeSuffix(" please").trim()

    /** Splits "turn on torch and open camera" only when every part makes sense by itself. */
    fun parseAll(raw: String, people: List<String> = emptyList()): List<Command> {
        val whole = parse(raw, people)
        if (whole is Command.Message || whole is Command.Search || whole is Command.CalendarEvent) return listOf(whole)
        val parts = clean(raw).split(joiner)
        if (parts.size > 1) {
            val commands = parts.map { parse(it, people) }
            if (commands.none { it is Command.Unknown }) return commands
        }
        return listOf(whole)
    }

    fun parse(raw: String, people: List<String> = emptyList()): Command {
        val t = clean(raw)
        if (t.isEmpty()) return Command.Unknown(raw)
        return message(t, people)
            ?: calendar(t)
            ?: timer(t)
            ?: alarm(t)
            ?: search(t)
            ?: media(t)
            ?: call(t)
            ?: navigate(t)
            ?: device(t)
            ?: fact(t)
            ?: open(t)
            ?: Command.Unknown(raw.trim())
    }

    private fun match(pattern: String, t: String): List<String>? =
        Regex("^(?:$pattern)$").find(t)?.groupValues?.drop(1)?.map { it.trim() }

    // ---- messages -------------------------------------------------------------------------

    private fun message(t: String, people: List<String>): Command? {
        // "mummy ko whatsapp karo ki main late aaunga"
        match("(.+?) ko (whatsapp|whats app|message|msg|sms|text)(?: message)?(?: (?:pe|par))?(?: message)?(?: $DO)?(?: (?:ki|ke) )?(.*)", t)
            ?.let { (who, app, text) -> return Command.Message(who, text.removePrefix("ki "), app.startsWith("whats")) }

        val m = match(
            "(?:send )?(?:a |an )?(whatsapp|whats app|message|msg|sms|text)(?: (?:message|msg|text))?(?: to)? (.+)", t
        ) ?: return null
        if (m[1] in setOf("kholo", "khol do", "open karo", "chalao", "app")) return null
        var whatsapp = m[0].startsWith("whats")
        var rest = m[1]
        Regex(" (?:on|via|through) whats ?app\\b").find(rest)?.let {
            whatsapp = true
            rest = rest.removeRange(it.range).trim()
        }
        match("(.+?) (?:saying that|saying|that says|that|ki) (.+)", rest)
            ?.let { (who, text) -> return Command.Message(who, text, whatsapp) }
        // No "saying": use the longest saved name, otherwise the first word.
        val known = people.map { it.lowercase() }.filter { rest == it || rest.startsWith("$it ") }.maxByOrNull { it.length }
        val who = known ?: rest.substringBefore(' ')
        return Command.Message(who, rest.removePrefix(who).trim(), whatsapp)
    }

    private fun calendar(t: String): Command? =
        match("(?:remind me to|remind me about|remind me|set a reminder to|set a reminder for|set reminder to|set reminder for|add (?:an? )?(?:event|meeting)|create (?:an? )?(?:event|meeting)|schedule) (.+)", t)
            ?.let { Command.CalendarEvent(it[0]) }
            ?: match("(.+?) (?:yaad dilana|yaad dila dena|yaad dilao)", t)?.let { Command.CalendarEvent(it[0]) }

    // ---- time -----------------------------------------------------------------------------

    private val numberWords = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8,
        "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "fifteen" to 15, "twenty" to 20, "thirty" to 30,
        "ek" to 1, "do" to 2, "teen" to 3, "char" to 4, "chaar" to 4, "paanch" to 5, "panch" to 5, "chhe" to 6,
        "che" to 6, "saat" to 7, "aath" to 8, "nau" to 9, "das" to 10, "gyarah" to 11, "barah" to 12,
        "pandrah" to 15, "bees" to 20, "tees" to 30
    )

    private fun digits(t: String) = t.split(" ").joinToString(" ") { numberWords[it]?.toString() ?: it }

    private fun duration(t: String): Int? {
        var total = 0L
        Regex("(\\d{1,4})[ -]?(hours?|hrs?|ghante|ghanta|minutes?|mins?|minat|seconds?|secs?)\\b").findAll(digits(t.replace(Regex("\\ban? (?=hour|minute|ghant)"), "1 "))).forEach {
            val n = it.groupValues[1].toLong()
            total += when (it.groupValues[2][0]) { 'h', 'g' -> n * 3600; 'm' -> n * 60; else -> n }
        }
        return if (total in 1..86_400) total.toInt() else null
    }

    private fun timer(t: String): Command? {
        val asks = Regex("\\btimer\\b").containsMatchIn(t) ||
            (Regex("\\b(alarm|wake me)\\b").containsMatchIn(t) && Regex("\\b(in|after|baad|mein)\\b").containsMatchIn(t))
        return if (asks) duration(t)?.let { Command.Timer(it) } else null
    }

    private fun alarm(t: String): Command? {
        if (!Regex("\\b(alarm|wake me|utha dena|utha do|jaga dena|jaga do)\\b").containsMatchIn(t)) return null
        val d = digits(t.replace(Regex("\\b(laga|kar|utha|jaga|bana) do\\b"), " ").replace(Regex("\\s+"), " ").trim())
        val m = Regex("\\b(\\d{1,2})(?:[:. ](\\d{2}))?(?: ?(am|pm))?\\b").find(d) ?: return null
        var h = m.groupValues[1].toInt()
        var min = m.groupValues[2].ifEmpty { "0" }.toInt()
        if (h > 23 || min > 59) return null
        when {
            Regex("\\b(saade|sade|saadhe) \\d").containsMatchIn(d) || "half past" in d -> min = 30
            Regex("\\b(sava|sawa) \\d").containsMatchIn(d) -> min = 15
            Regex("\\b(paune|pone) \\d").containsMatchIn(d) -> { min = 45; h = if (h == 1) 12 else h - 1 }
        }
        val pm = m.groupValues[3] == "pm" || Regex("\\b(evening|afternoon|night|tonight|shaam|sham|raat|dopahar)\\b").containsMatchIn(d)
        val am = m.groupValues[3] == "am" || Regex("\\b(morning|subah|savere)\\b").containsMatchIn(d)
        val night = Regex("\\b(night|tonight|raat)\\b").containsMatchIn(d)
        return when {
            am -> Command.Alarm(if (h == 12) 0 else h, min, true)
            // "raat 12 baje" is midnight and "raat 2 baje" is 2 AM.
            m.groupValues[3].isEmpty() && night && (h == 12 || h in 1..4) -> Command.Alarm(h % 12, min, true)
            pm -> Command.Alarm(if (h < 12) h + 12 else h, min, true)
            else -> Command.Alarm(h, min, h == 0 || h > 12)
        }
    }

    /** "Alarm at 7" with no am/pm means whichever 7 comes next. */
    fun nextHour(hour: Int, minute: Int, nowHour: Int, nowMinute: Int): Int {
        val now = nowHour * 60 + nowMinute
        return listOf(hour % 12, hour % 12 + 12).minByOrNull { ((it * 60 + minute - now - 1) + 1440) % 1440 }!!
    }

    // ---- search and music -------------------------------------------------------------------

    private val sites = mapOf(
        "youtube" to Site.YOUTUBE, "you tube" to Site.YOUTUBE, "my drive" to Site.DRIVE, "google drive" to Site.DRIVE,
        "drive" to Site.DRIVE, "google maps" to Site.MAPS, "maps" to Site.MAPS, "map" to Site.MAPS,
        "play store" to Site.PLAY_STORE, "playstore" to Site.PLAY_STORE, "amazon" to Site.AMAZON,
        "flipkart" to Site.FLIPKART, "google" to Site.WEB, "chrome" to Site.WEB, "internet" to Site.WEB, "web" to Site.WEB
    )
    private val sitePattern = sites.keys.sortedByDescending { it.length }.joinToString("|")

    private val googleApps = setOf("pay", "photos", "keep", "docs", "sheets", "slides", "meet", "drive", "maps", "map", "chrome",
        "play", "calendar", "translate", "lens", "kholo", "khol", "open", "chalao")

    private fun search(t: String): Command? {
        match("(?:search|find|look up|look for)(?: for)? (.+) (?:on|in) (?:the )?($sitePattern)", t)
            ?.let { return Command.Search(it[0], sites.getValue(it[1])) }
        match("search (?:on |in )?($sitePattern) for (.+)", t)?.let { return Command.Search(it[1], sites.getValue(it[0])) }
        match("($sitePattern) (?:pe|par|mein|me) (.+?) (?:search karo|search kar do|dhundo|dhoondo|khojo)", t)
            ?.let { return Command.Search(it[1], sites.getValue(it[0])) }
        match("(?:install|download) (.+?)(?: app)?", t)?.let { return Command.Search(it[0], Site.PLAY_STORE) }
        match("(?:search for|search|google|look up|find) (.+)", t)
            ?.takeIf { !(t.startsWith("google ") && it[0].substringBefore(' ') in googleApps) }
            ?.let { return Command.Search(it[0], Site.WEB) }
        match("(.+?) (?:search karo|search kar do|dhundo|dhoondo|khojo)", t)?.let { return Command.Search(it[0], Site.WEB) }
        return match("((?:what|who|how|why|where|when|which)(?:'s| is| are| was| to| do| does| did| can)? .+)", t)
            ?.takeIf { fact(t) == null }
            ?.let { Command.Search(it[0], Site.WEB) }
    }

    private val songWords = setOf("music", "song", "songs", "the", "gaana", "gana", "gaane", "gane", "this", "track", "my", "a", "some",
        "karo", "kar", "do", "bajao", "video", "wala")

    private fun media(t: String): Command? {
        val words = t.split(" ")
        val core = words.filter { it !in songWords }.joinToString(" ")
        when (core) {
            "pause", "stop", "roko", "rok", "band" -> if (words.size > 1 || core != "band") return Command.Media(MediaKey.PAUSE)
            "play", "resume", "continue", "chalao", "chala" ->
                return Command.Media(MediaKey.PLAY)
            "next", "skip", "agla", "play next", "agla chalao" -> return Command.Media(MediaKey.NEXT)
            "previous", "pichla", "play previous", "pichla chalao", "last" -> return Command.Media(MediaKey.PREVIOUS)
            "" -> if ("bajao" in words) return Command.Media(MediaKey.PLAY)
        }
        if (t == "play store" || t == "play games") return null
        match("play (.+?)(?: (?:on|in) (youtube|you tube|spotify))?", t)
            ?.let { return Command.Play(it[0], it[1] == "spotify") }
        match("(?:(youtube|spotify) (?:pe|par) )?(.+?) (?:bajao|baja do|(?:ka |ke |ki )?(?:gaana|gana|gaane|gane|song|songs|video) (?:chalao|chala do|lagao|laga do))", t)
            ?.let { return Command.Play(it[1], it[0] == "spotify") }
        return null
    }

    // ---- calls and navigation ----------------------------------------------------------------

    private fun call(t: String): Command? =
        match("(?:make a call to|call|phone|dial|ring) (?:to )?(.+)", t)
            ?.takeIf { it[0] !in setOf("kholo", "history", "log", "logs", "app") }
            ?.let { Command.Call(it[0]) }
            ?: match("(.+?) ko (?:call|phone|fone)(?: $DO)?", t)?.let { Command.Call(it[0]) }

    private fun navigate(t: String): Command? =
        match("(?:navigate to|navigate|take me to|directions to|directions for|route to|show me the way to|go to) (.+)", t)
            ?.takeIf { !(t.startsWith("go to") && (it[0].endsWith("settings") || it[0] == "home")) || "home" == it[0] && !t.startsWith("go to") }
            ?.let { Command.Navigate(it[0]) }
            ?: match("(.+?) (?:ka|ke liye) (?:rasta|raasta)(?: (?:dikhao|batao|bata do))?", t)?.let { Command.Navigate(it[0]) }
            ?: match("(.+?) (?:le chalo)", t)?.let { Command.Navigate(it[0]) }

    // ---- phone controls ------------------------------------------------------------------------

    private val controlWords = setOf(
        "open", "turn", "switch", "on", "off", "the", "my", "settings", "setting", "enable", "disable", "start", "stop", "go", "to",
        "show", "karo", "kar", "do", "kardo", "chalu", "band", "bandh", "kholo", "khol", "chalao", "chala", "jala", "jalao", "bujha",
        "bujhao", "mode", "phone", "launch"
    )
    private val pages = mapOf(
        "wifi" to Page.WIFI, "wi-fi" to Page.WIFI, "wi fi" to Page.WIFI, "internet" to Page.WIFI, "bluetooth" to Page.BLUETOOTH,
        "hotspot" to Page.HOTSPOT, "mobile data" to Page.MOBILE_DATA, "data" to Page.MOBILE_DATA, "airplane" to Page.AIRPLANE,
        "aeroplane" to Page.AIRPLANE, "flight" to Page.AIRPLANE, "location" to Page.LOCATION, "gps" to Page.LOCATION,
        "display" to Page.DISPLAY, "brightness" to Page.DISPLAY, "battery saver" to Page.BATTERY, "power saving" to Page.BATTERY,
        "sound" to Page.SOUND, "ringtone" to Page.SOUND
    )

    private fun device(t: String): Command? {
        val words = t.split(" ")
        val core = words.filter { it !in controlWords }.joinToString(" ")
        val off = offWord.containsMatchIn(t)

        if (core in setOf("torch", "flashlight", "flash light", "flash")) return Command.Torch(!off)
        pages[core]?.let { if (words.size > core.split(" ").size) return Command.OpenSettings(it) }
        if (core.isEmpty() && ("settings" in words || "setting" in words)) return Command.OpenSettings(Page.MAIN)

        if (Regex("\\b(volume|awaaz|awaz)\\b").containsMatchIn(t) || t == "mute" || t.startsWith("mute ")) {
            Regex("(\\d{1,3})").find(t)?.let { return Command.Volume(VolumeChange.SET, it.value.toInt().coerceIn(0, 100)) }
            return when {
                Regex("\\b(mute|off|band|zero)\\b").containsMatchIn(t) -> Command.Volume(VolumeChange.MUTE)
                Regex("\\b(full|max|maximum|poora|pura)\\b").containsMatchIn(t) -> Command.Volume(VolumeChange.MAX)
                Regex("\\b(down|low|lower|decrease|reduce|kam|dheere)\\b").containsMatchIn(t) -> Command.Volume(VolumeChange.DOWN)
                Regex("\\b(up|high|higher|increase|raise|badhao|badha|zyada|tez)\\b").containsMatchIn(t) -> Command.Volume(VolumeChange.UP)
                else -> null
            }
        }
        if (Regex("\\b(record|make|shoot)\\b.*\\bvideo\\b").containsMatchIn(t) || t.startsWith("video banao")) return Command.Camera(true)
        if (Regex("\\b(take|click|khicho|kheecho|khincho|lo)\\b.*").containsMatchIn(t) &&
            Regex("\\b(photo|picture|selfie|pic)\\b").containsMatchIn(t)) return Command.Camera(false)
        if (core == "camera") return Command.Camera(false)
        return null
    }

    private fun fact(t: String): Command? = when {
        t in setOf("help", "what can you do", "kya kar sakte ho", "madad") -> Command.Help
        Regex("^(what('s| is)? the time( now)?|what time is it( now)?|tell me the time|time|time batao|kitne baje( hai| hain)?|time kya hua( hai)?|kya time hua( hai)?)$").matches(t) -> Command.Tell(Fact.TIME)
        Regex("^(what('s| is)? (the |today's )?(date|day)( today| is it)?|what day is it( today)?|date|date batao|today's date|aaj kya (date|tarikh|din) hai|aaj kaun sa din hai)$").matches(t) -> Command.Tell(Fact.DATE)
        Regex("^(battery|battery (level|percentage|status)|how much battery.*|what('s| is) (the |my )?battery.*|battery kitni.*|kitni battery.*|battery batao)$").matches(t) -> Command.Tell(Fact.BATTERY)
        else -> null
    }

    private fun open(t: String): Command? =
        match("(?:open|launch|start|run|show me|show|go to) (?:up )?(?:the |my )?(.+?)(?: app| application)?", t)?.let { Command.OpenApp(it[0]) }
            ?: match("(?:mera |meri )?(.+?)(?: app)? (?:kholo|khol do|kholna|khol|open karo|open kar do|open|chalao|chala do|chalu karo|start karo|dikhao)", t)
                ?.let { Command.OpenApp(it[0]) }
}

/** Finds the installed app the person meant, allowing for speech recognition spelling. */
object NameMatcher {
    private val aliases = mapOf(
        "google drive" to listOf("drive"), "my drive" to listOf("drive"), "sky drive" to listOf("onedrive", "drive"),
        "skydrive" to listOf("onedrive", "drive"), "insta" to listOf("instagram"), "fb" to listOf("facebook"),
        "yt" to listOf("youtube"), "gpay" to listOf("google pay", "gpay"), "google pay" to listOf("gpay", "google pay"),
        "google photos" to listOf("photos"), "google maps" to listOf("maps"), "map" to listOf("maps"),
        "browser" to listOf("chrome"), "mail" to listOf("gmail"), "email" to listOf("gmail"), "twitter" to listOf("x"),
        "dialer" to listOf("phone"), "sms" to listOf("messages"), "messages" to listOf("messages", "messaging"),
        "gallery" to listOf("gallery", "photos"), "music" to listOf("music", "yt music", "spotify"), "watch" to listOf("clock"),
        "mom" to listOf("mummy", "maa", "mum"), "mum" to listOf("mummy", "mom", "maa"), "mummy" to listOf("mom", "maa", "mum"),
        "maa" to listOf("mummy", "mom", "mum"), "dad" to listOf("papa", "daddy"), "papa" to listOf("dad", "daddy")
    )

    /** Index of the best match in [labels], or -1. */
    fun best(query: String, labels: List<String>): Int {
        val wanted = query.lowercase().trim()
        val candidates = listOf(wanted) + aliases[wanted].orEmpty()
        for (candidate in candidates) {
            val scored = labels.indices.map { it to score(candidate, labels[it].lowercase()) }.filter { it.second > 0 }
            val top = scored.maxByOrNull { it.second }
            // A weak match on the raw words should not beat a known alias.
            if (top != null && (top.second >= 80 || aliases[wanted] == null || candidate != wanted)) return top.first
        }
        return -1
    }

    private fun score(q: String, label: String): Int {
        val a = q.filter { it.isLetterOrDigit() }
        val b = label.filter { it.isLetterOrDigit() }
        if (a.isEmpty() || b.isEmpty()) return 0
        if (a == b) return 100
        if (a.length < 3) return 0
        val short = (20 - (b.length - a.length)).coerceIn(0, 19)
        if (label.startsWith("$q ")) return 80 + short
        if (" $label ".contains(" $q ")) return 60 + short
        if (b.startsWith(a)) return 40 + short
        if (b.length >= 4 && " $q ".contains(" $label ")) return 40
        if (a.length >= 5 && distance(a, b) <= if (a.length >= 8) 2 else 1) return 30
        return 0
    }

    private fun distance(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1)
            next[0] = i
            for (j in 1..b.length)
                next[j] = minOf(next[j - 1] + 1, row[j] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            row = next
        }
        return row[b.length]
    }
}
