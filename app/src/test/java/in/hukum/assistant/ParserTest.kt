package `in`.hukum.assistant

import `in`.hukum.assistant.Command.*
import org.junit.Assert.assertEquals
import org.junit.Test

class ParserTest {
    private val people = listOf("Mummy", "Rahul", "Rahul Sharma")
    private fun check(vararg cases: Pair<String, Command>) {
        val wrong = cases.mapNotNull { (said, want) ->
            val got = Parser.parse(said, people)
            if (got == want) null else "\"$said\"\n   want $want\n   got  $got"
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test fun apps() = check(
        "Open my Drive" to OpenApp("drive"), "Hey Hukum, please open WhatsApp." to OpenApp("whatsapp"),
        "drive kholo" to OpenApp("drive"), "youtube chalao" to OpenApp("youtube"), "whatsapp kholo" to OpenApp("whatsapp"),
        "launch the calculator app" to OpenApp("calculator"), "instagram open karo" to OpenApp("instagram"),
        "open play store" to OpenApp("play store"), "google drive kholo" to OpenApp("google drive"), "google pay kholo" to OpenApp("google pay"),
        "open whatsapp" to OpenApp("whatsapp"), "open messages" to OpenApp("messages"), "phone kholo" to OpenApp("phone"),
        "open phone" to OpenApp("phone"), "open google" to OpenApp("google"), "open wifi analyzer" to OpenApp("wifi analyzer"),
        "open clock" to OpenApp("clock"), "open calendar" to OpenApp("calendar"), "open google maps" to OpenApp("google maps"))

    @Test fun calls() = check(
        "Call Mummy" to Call("mummy"), "mummy ko call karo" to Call("mummy"), "rahul ko phone lagao" to Call("rahul"),
        "dial 98765 43210" to Call("98765 43210"), "call rahul sharma" to Call("rahul sharma"))

    @Test fun messages() = check(
        "send a WhatsApp message to Mummy saying I will be late" to Message("mummy", "i will be late", true),
        "whatsapp rahul sharma are you coming" to Message("rahul sharma", "are you coming", true),
        "message rahul on whatsapp saying call me" to Message("rahul", "call me", true),
        "text rahul i am here" to Message("rahul", "i am here", false),
        "mummy ko whatsapp karo ki main late aaunga" to Message("mummy", "main late aaunga", true),
        "mummy ko message bhejo" to Message("mummy", "", false),
        "whatsapp mummy open the door" to Message("mummy", "open the door", true))

    @Test fun times() = check(
        "set an alarm for 7:30 am" to Alarm(7, 30, true), "set alarm for 6 p.m." to Alarm(18, 0, true),
        "subah 7 baje ka alarm lagao" to Alarm(7, 0, true), "shaam saade 6 baje alarm lagao" to Alarm(18, 30, true),
        "paune 8 baje alarm" to Alarm(7, 45, false), "wake me up at five" to Alarm(5, 0, false),
        "raat 12 baje alarm" to Alarm(0, 0, true), "raat 10 baje alarm" to Alarm(22, 0, true),
        "alarm at 12 am" to Alarm(0, 0, true), "alarm at 12 pm" to Alarm(12, 0, true), "alarm 6 30" to Alarm(6, 30, false),
        "subah saat baje utha dena" to Alarm(7, 0, true), "alarm laga do 7 baje" to Alarm(7, 0, false),
        "set a timer for an hour" to Timer(3600),
        "set a timer for 10 minutes" to Timer(600), "1 hour 30 minutes timer" to Timer(5400),
        "10 minute ka timer lagao" to Timer(600), "wake me in 20 minutes" to Timer(1200), "timer for five minutes" to Timer(300))

    @Test fun phone() = check(
        "turn on the torch" to Torch(true), "torch jalao" to Torch(true), "torch band karo" to Torch(false),
        "switch off flashlight" to Torch(false), "volume up" to Volume(VolumeChange.UP),
        "awaaz kam karo" to Volume(VolumeChange.DOWN), "set volume to 50%" to Volume(VolumeChange.SET, 50),
        "mute" to Volume(VolumeChange.MUTE), "volume full karo" to Volume(VolumeChange.MAX),
        "turn on wifi" to OpenSettings(Page.WIFI), "bluetooth on karo" to OpenSettings(Page.BLUETOOTH),
        "open settings" to OpenSettings(Page.MAIN), "open wifi settings" to OpenSettings(Page.WIFI),
        "take a selfie" to Camera(false), "photo khicho" to Camera(false), "open camera" to Camera(false),
        "record a video" to Camera(true), "what time is it" to Tell(Fact.TIME), "kitne baje hain" to Tell(Fact.TIME),
        "what's the date" to Tell(Fact.DATE), "battery kitni hai" to Tell(Fact.BATTERY), "what can you do" to Help)

    @Test fun media() = check(
        "play kesariya on spotify" to Play("kesariya", true), "play arijit singh songs" to Play("arijit singh songs", false),
        "arijit singh ke gaane chalao" to Play("arijit singh", false), "kesariya bajao" to Play("kesariya", false),
        "play music" to Media(MediaKey.PLAY), "pause" to Media(MediaKey.PAUSE), "next song" to Media(MediaKey.NEXT),
        "gaana band karo" to Media(MediaKey.PAUSE), "agla gaana" to Media(MediaKey.NEXT), "stop the music" to Media(MediaKey.PAUSE))

    @Test fun search() = check(
        "search resume in my drive" to Search("resume", Site.DRIVE), "search for shoes on amazon" to Search("shoes", Site.AMAZON),
        "youtube pe vlsi lectures search karo" to Search("vlsi lectures", Site.YOUTUBE),
        "search torch price on flipkart" to Search("torch price", Site.FLIPKART), "install telegram" to Search("telegram", Site.PLAY_STORE),
        "who is the president of india" to Search("who is the president of india", Site.WEB),
        "navigate to chennai central" to Navigate("chennai central"), "marina beach ka rasta dikhao" to Navigate("marina beach"),
        "remind me to pay rent" to CalendarEvent("pay rent"), "sdfgh" to Unknown("sdfgh"))

    @Test fun chains() {
        assertEquals(listOf(Torch(true), Camera(false)), Parser.parseAll("turn on torch and open camera"))
        assertEquals(listOf(Volume(VolumeChange.UP), OpenApp("spotify")), Parser.parseAll("volume up then open spotify"))
        assertEquals(listOf(Play("rock and roll", false)), Parser.parseAll("play rock and roll"))
        assertEquals(1, Parser.parseAll("whatsapp mummy open the door and call papa", people).size)
    }

    @Test fun nextAlarm() {
        assertEquals(19, Parser.nextHour(7, 0, 11, 42)); assertEquals(7, Parser.nextHour(7, 0, 22, 0))
        assertEquals(12, Parser.nextHour(12, 0, 9, 0)); assertEquals(0, Parser.nextHour(12, 0, 13, 0))
    }

    @Test fun names() {
        val apps = listOf("Drive", "OneDrive", "WhatsApp", "WhatsApp Business", "YouTube", "YouTube Music", "Photos", "X", "GPay", "Maps", "Instagram")
        fun pick(q: String) = apps.getOrNull(NameMatcher.best(q, apps))
        assertEquals("Drive", pick("drive")); assertEquals("Drive", pick("google drive")); assertEquals("OneDrive", pick("one drive"))
        assertEquals("OneDrive", pick("sky drive")); assertEquals("WhatsApp", pick("whats app")); assertEquals("YouTube", pick("you tube"))
        assertEquals("YouTube Music", pick("youtube music")); assertEquals("X", pick("twitter")); assertEquals("GPay", pick("google pay"))
        assertEquals("Instagram", pick("instagam")); assertEquals("Photos", pick("gallery")); assertEquals(null, pick("telegram"))
    }
}
