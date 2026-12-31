package `in`.hukum.assistant

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.view.KeyEvent
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** What to say after a command, plus an optional yes/no question or a missing contact. */
class Reply(val say: String, val onYes: (() -> Reply)? = null, val needsPerson: String? = null)

/**
 * Runs commands using only documented Android intents and APIs. It never controls other apps' screens, so it needs
 * no accessibility service: messages open pre-filled and the person presses Send.
 */
class Executor(private val activity: Activity, private val store: Store) {

    fun run(command: Command): Reply = when (command) {
        is Command.OpenApp -> openApp(command.name)
        is Command.Call -> call(command.who)
        is Command.Message -> message(command)
        is Command.Alarm -> alarm(command)
        is Command.Timer -> timer(command.seconds)
        is Command.Torch -> torch(command.on)
        is Command.Volume -> volume(command)
        is Command.Media -> media(command.key)
        is Command.Play -> play(command)
        is Command.Navigate -> view("Finding the way to ${command.place}", "https://www.google.com/maps/dir/?api=1&destination=" + enc(command.place))
        is Command.Search -> search(command)
        is Command.OpenSettings -> settings(command.page)
        is Command.Camera -> start(
            if (command.video) "Opening the video camera" else "Opening the camera",
            Intent(if (command.video) MediaStore.INTENT_ACTION_VIDEO_CAMERA else MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        )
        is Command.Tell -> tell(command.what)
        is Command.CalendarEvent -> start(
            "Opening your calendar. Pick a time and save it.",
            Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.Events.TITLE, command.title.replaceFirstChar { it.uppercase() })
        )
        Command.Help -> Reply("I can open apps, call, message, play music, set alarms and timers, search, navigate, and control the torch and volume.")
        is Command.Unknown -> Reply(
            "I don't know how to do that. Should I search the web for it?",
            onYes = { search(Command.Search(command.text, Site.WEB)) }
        )
    }

    // ---- apps -------------------------------------------------------------------------------

    private fun openApp(name: String): Reply {
        val pm = activity.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val labels = apps.map { it.loadLabel(pm).toString() }
        val i = NameMatcher.best(name, labels)
        if (i < 0) return Reply("I couldn't find $name on this phone. Should I look on the Play Store?",
            onYes = { search(Command.Search(name, Site.PLAY_STORE)) })
        val info = apps[i].activityInfo
        return start(
            "Opening ${labels[i]}",
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(ComponentName(info.packageName, info.name))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        )
    }

    // ---- people -----------------------------------------------------------------------------

    private fun numberIn(text: String): String? =
        text.takeIf { Regex("[+\\d][\\d \\-]{1,17}").matches(it) }?.filter { it.isDigit() || it == '+' }

    private fun call(who: String): Reply {
        val typed = numberIn(who)
        val (name, number) = if (typed != null) typed to typed else store.findPerson(who)
            ?: return Reply("I don't have a number for $who yet. Choose the contact once and I'll remember it.", needsPerson = who)
        // Short numbers can be emergency or service lines, so those always go through the dialer.
        val direct = number.length > 6 &&
            activity.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        if (!direct) return start("Dialing $name. Press call to start.", Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
        return Reply("Call $name?", onYes = { start("Calling $name", Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null))) })
    }

    private fun message(m: Command.Message): Reply {
        val typed = numberIn(m.who)
        val (name, number) = if (typed != null) typed to typed else store.findPerson(m.who)
            ?: return Reply("I don't have a number for ${m.who} yet. Choose the contact once and I'll remember it.", needsPerson = m.who)
        val text = m.text.replaceFirstChar { it.uppercase() }
        val say = if (text.isEmpty()) "Opening your chat with $name" else "Your message to $name is ready. Press send."
        if (!m.whatsapp) return start(say, Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).putExtra("sms_body", text))
        val query = if (text.isEmpty()) "" else "?text=" + enc(text)
        return view(say, "https://wa.me/" + international(number) + query)
    }

    private fun international(number: String): String {
        val phone = activity.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        val country = listOf(phone.simCountryIso.orEmpty(), Locale.getDefault().country, "IN").first { it.length == 2 }
        return (PhoneNumberUtils.formatNumberToE164(number, country.uppercase(Locale.ROOT)) ?: number).filter { it.isDigit() }
    }

    // ---- time -------------------------------------------------------------------------------

    private fun alarm(a: Command.Alarm): Reply {
        val now = Calendar.getInstance()
        val hour = if (a.meridiemKnown) a.hour
        else Parser.nextHour(a.hour, a.minute, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE))
        val at = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, a.minute) }
        return start(
            "Alarm set for " + format("h:mm a", at.time),
            Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, a.minute).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        )
    }

    private fun timer(seconds: Int): Reply {
        val parts = listOf(seconds / 3600 to "hour", seconds / 60 % 60 to "minute", seconds % 60 to "second")
            .filter { it.first > 0 }.joinToString(" ") { (n, unit) -> "$n $unit" + if (n == 1) "" else "s" }
        return start(
            "Timer set for $parts",
            Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        )
    }

    private fun tell(what: Fact): Reply = Reply(
        when (what) {
            Fact.TIME -> "It's " + format("h:mm a", Date())
            Fact.DATE -> "Today is " + format("EEEE, d MMMM yyyy", Date())
            Fact.BATTERY -> {
                val battery = activity.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                "Your battery is at ${battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)} percent"
            }
        }
    )

    private fun format(pattern: String, date: Date) = SimpleDateFormat(pattern, Locale.ENGLISH).format(date)

    // ---- phone controls -----------------------------------------------------------------------

    private fun torch(on: Boolean): Reply = try {
        val camera = activity.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = camera.cameraIdList.firstOrNull {
            camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        if (id == null) Reply("This phone has no torch")
        else {
            camera.setTorchMode(id, on)
            Reply(if (on) "Torch on" else "Torch off")
        }
    } catch (e: Exception) {
        Reply("The torch is busy. Close the camera and try again.")
    }

    private fun audio() = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private fun volume(v: Command.Volume): Reply = try {
        val audio = audio()
        val stream = AudioManager.STREAM_MUSIC
        val max = audio.getStreamMaxVolume(stream)
        val now = audio.getStreamVolume(stream)
        val step = (max * 0.2).roundToInt().coerceAtLeast(1)
        val target = when (v.change) {
            VolumeChange.UP -> now + step
            VolumeChange.DOWN -> now - step
            VolumeChange.MAX -> max
            VolumeChange.MUTE -> 0
            VolumeChange.SET -> (max * v.percent / 100.0).roundToInt()
        }.coerceIn(0, max)
        audio.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI)
        Reply(if (target == 0) "Muted" else "Volume ${target * 100 / max} percent")
    } catch (e: SecurityException) {
        Reply("Android blocked the volume change. Turn off Do Not Disturb and try again.")
    }

    private fun media(key: MediaKey): Reply {
        val (code, say) = when (key) {
            MediaKey.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY to "Playing"
            MediaKey.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE to "Paused"
            MediaKey.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT to "Next"
            MediaKey.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS to "Previous"
        }
        val time = SystemClock.uptimeMillis()
        audio().dispatchMediaKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_DOWN, code, 0))
        audio().dispatchMediaKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_UP, code, 0))
        return Reply(say)
    }

    private fun settings(page: Page): Reply {
        val (action, name) = when (page) {
            Page.WIFI -> "android.settings.WIFI_SETTINGS" to "Wi-Fi"
            Page.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS to "Bluetooth"
            Page.HOTSPOT -> Settings.ACTION_WIRELESS_SETTINGS to "hotspot"
            Page.MOBILE_DATA -> "android.settings.panel.action.INTERNET_CONNECTIVITY" to "mobile data"
            Page.AIRPLANE -> Settings.ACTION_AIRPLANE_MODE_SETTINGS to "airplane mode"
            Page.LOCATION -> Settings.ACTION_LOCATION_SOURCE_SETTINGS to "location"
            Page.DISPLAY -> Settings.ACTION_DISPLAY_SETTINGS to "display"
            Page.BATTERY -> "android.settings.BATTERY_SAVER_SETTINGS" to "battery saver"
            Page.SOUND -> Settings.ACTION_SOUND_SETTINGS to "sound"
            Page.MAIN -> Settings.ACTION_SETTINGS to "phone"
        }
        val say = if (page == Page.MAIN) "Opening settings" else "Android only lets you switch this yourself. Here are the $name settings."
        return if (launch(Intent(action)) || launch(Intent(Settings.ACTION_SETTINGS))) Reply(say) else Reply("I couldn't open settings")
    }

    // ---- web and media search --------------------------------------------------------------------

    private fun play(p: Command.Play): Reply =
        if (p.spotify) view("Finding ${p.query} on Spotify", "https://open.spotify.com/search/" + enc(p.query))
        else view("Finding ${p.query} on YouTube", "https://www.youtube.com/results?search_query=" + enc(p.query))

    private fun search(s: Command.Search): Reply {
        val q = enc(s.query)
        val (where, url) = when (s.site) {
            Site.WEB -> "the web" to "https://www.google.com/search?q=$q"
            Site.YOUTUBE -> "YouTube" to "https://www.youtube.com/results?search_query=$q"
            Site.DRIVE -> "Drive" to "https://drive.google.com/drive/search?q=$q"
            Site.MAPS -> "Maps" to "https://www.google.com/maps/search/?api=1&query=$q"
            Site.PLAY_STORE -> "the Play Store" to "https://play.google.com/store/search?c=apps&q=$q"
            Site.AMAZON -> "Amazon" to "https://www.amazon.in/s?k=$q"
            Site.FLIPKART -> "Flipkart" to "https://www.flipkart.com/search?q=$q"
        }
        return view("Searching $where for ${s.query}", url)
    }

    private fun enc(text: String): String = Uri.encode(text)

    private fun view(say: String, url: String) = start(say, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    private fun start(say: String, intent: Intent) =
        if (launch(intent)) Reply(say) else Reply("No app on this phone could do that")

    private fun launch(intent: Intent): Boolean = try {
        activity.startActivity(intent)
        true
    } catch (e: Exception) { // no matching app, or the target app refused
        false
    }
}
