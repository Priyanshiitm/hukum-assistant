package `in`.hukum.assistant

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity() {

    companion object {
        const val ACTION_LISTEN = "in.hukum.assistant.LISTEN"
        private const val ASK_MIC = 1
        private const val ASK_CALL = 2
        private const val PICK_FOR_COMMAND = 3
        private const val PICK_TO_SAVE = 4
        private const val TEXT = 0xFFF2F7F5.toInt()
        private const val SOFT = 0xFFA9C3C4.toInt()
        private const val PANEL = 0xFF0C4350.toInt()
        private const val INK = 0xFF06303A.toInt()
        private const val MARIGOLD = 0xFFFFB703.toInt()
    }

    private lateinit var store: Store
    private lateinit var executor: Executor
    private lateinit var heard: TextView
    private lateinit var reply: TextView
    private lateinit var yesNo: View
    private lateinit var examples: View
    private lateinit var mic: MicView

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private var onYes: (() -> Reply)? = null
    private var pendingCommand: Command? = null
    private var pendingName = ""
    private var listenWhenShown = false
    private var shown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        executor = Executor(this, store)
        pendingName = savedInstanceState?.getString("pendingName").orEmpty()
        setContentView(buildScreen())
        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) tts?.language = Locale("en", "IN")
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            @Deprecated("Required by the base class")
            override fun onError(id: String?) {}
            override fun onDone(id: String?) {
                // After a yes/no question, listen for the answer.
                if (id == "ask") runOnUiThread { if (onYes != null && shown) listen() }
            }
        })
        if (savedInstanceState == null) checkLaunch(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        checkLaunch(intent)
    }

    private fun checkLaunch(intent: Intent?) {
        if (intent?.action == Intent.ACTION_ASSIST || intent?.action == ACTION_LISTEN) listenWhenShown = true
    }

    override fun onResume() {
        super.onResume()
        shown = true
        if (listenWhenShown) {
            listenWhenShown = false
            listen()
        }
    }

    override fun onPause() {
        shown = false
        stopListening()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pendingName", pendingName)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        recognizer?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }

    // ---- listening ------------------------------------------------------------------------------

    private fun listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return askForMic()
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            return show("Voice recognition is missing. Install or enable the Google app, or type your command below.")
        }
        tts?.stop()
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also {
            it.setRecognitionListener(listener)
            recognizer = it
        }
        heard.text = "Listening…"
        mic.listening = true
        r.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        )
    }

    private fun stopListening() {
        if (!mic.listening) return
        recognizer?.cancel()
        mic.listening = false
        heard.text = "Tap the mic and speak"
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
        override fun onRmsChanged(rmsdB: Float) { mic.level = (rmsdB + 2f) / 12f }

        override fun onPartialResults(partialResults: Bundle?) {
            if (mic.listening) first(partialResults)?.let { heard.text = it }
        }

        override fun onResults(results: Bundle?) {
            if (!mic.listening) return
            mic.listening = false
            val text = first(results)
            if (text == null) show("I didn't catch that. Tap the mic and try again.") else handle(text)
        }

        override fun onError(error: Int) {
            if (!mic.listening) return
            mic.listening = false
            heard.text = "Tap the mic and speak"
            show(
                when (error) {
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
                        "Voice recognition needs internet. Check your connection, or type your command."
                    SpeechRecognizer.ERROR_AUDIO -> "Another app is using the microphone."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Allow the microphone for Hukum and the Google app in Settings."
                    else -> "I didn't catch that. Tap the mic and try again."
                }
            )
        }

        private fun first(b: Bundle?) =
            b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun askForMic() {
        if (store.micExplained) return requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), ASK_MIC)
        AlertDialog.Builder(this)
            .setTitle("Use your microphone?")
            .setMessage(
                "Hukum records your voice to understand commands, only after you tap the mic or launch it as your assistant. " +
                    "It never listens in the background.\n\nYour phone's speech service (usually Google) turns the audio into text. " +
                    "Hukum does not store recordings or send them anywhere else."
            )
            .setPositiveButton("Agree") { _, _ ->
                store.micExplained = true
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), ASK_MIC)
            }
            .setNegativeButton("Not now", null)
            .show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        if (requestCode == ASK_MIC) {
            if (granted) listen()
            else show("Without the microphone you can still type commands. To allow it, open Settings, Apps, Hukum, Permissions.")
        }
        // With or without call permission we continue: the fallback is the phone's dialer.
        if (requestCode == ASK_CALL) pendingCommand?.let { pendingCommand = null; perform(it) }
    }

    // ---- running commands --------------------------------------------------------------------------

    private fun handle(text: String) {
        heard.text = text
        val question = onYes
        clearQuestion()
        if (question != null) {
            val answer = Parser.clean(text)
            if (Regex("(yes|yeah|yep|ok|okay|sure|haan|han|ha|ji|do it|kar do|karo)( (yes|please|call|call karo|ji|kar do|karo|do it))*").matches(answer)) return finish(question())
            if (Regex("(no|nope|nahi|nahin|na|cancel|mat karo|rehne do)( .*)?").matches(answer)) return show("Okay, cancelled")
        }
        val shortcut = store.shortcuts.entries.firstOrNull { it.key.equals(Parser.clean(text), ignoreCase = true) }
        val commands = Parser.parseAll(shortcut?.value ?: text, store.people.keys.toList())
        // Phone controls first, then the one command that opens another app.
        commands.filter { !it.leavesApp }.dropLast(if (commands.any { it.leavesApp }) 0 else 1).forEach { executor.run(it) }
        val leaving = commands.filter { it.leavesApp }
        perform(leaving.firstOrNull() ?: commands.last())
        if (leaving.size > 1) say("I can only open one app at a time, so I did the first one.")
    }

    private fun perform(command: Command) {
        if (command is Command.Call && !isShortNumber(command.who) && !callAsked &&
            checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        ) {
            callAsked = true
            pendingCommand = command
            return requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), ASK_CALL)
        }
        val result = executor.run(command)
        if (result.needsPerson != null) {
            pendingCommand = command
            pendingName = result.needsPerson
        }
        finish(result)
        if (result.needsPerson != null) pickContact(PICK_FOR_COMMAND)
    }

    private var callAsked = false
    private fun isShortNumber(who: String) = who.any { it.isDigit() } && who.count { it.isDigit() } <= 6

    private fun finish(result: Reply) {
        onYes = result.onYes
        yesNo.visibility = if (result.onYes != null) View.VISIBLE else View.GONE
        show(result.say, if (result.onYes != null) "ask" else "say")
    }

    private fun clearQuestion() {
        onYes = null
        yesNo.visibility = View.GONE
    }

    private fun show(text: String, id: String = "say") {
        reply.text = text
        examples.visibility = View.GONE
        say(text, id)
    }

    private fun say(text: String, id: String = "say") {
        if (ttsReady) tts?.speak(text, if (id == "ask") TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
    }

    // ---- people and shortcuts ------------------------------------------------------------------------

    /** The system contact picker shares only the contact that is chosen, so no contacts permission is needed. */
    private fun pickContact(request: Int) = try {
        startActivityForResult(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), request)
    } catch (e: Exception) {
        show("There's no contacts app on this phone")
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val command = pendingCommand
        pendingCommand = null
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        val number = contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?.filter { it.isDigit() || it == '+' }
        if (number.isNullOrEmpty() || pendingName.isEmpty()) return show("That contact has no phone number")
        store.people = store.people + (pendingName to number)
        if (requestCode == PICK_FOR_COMMAND && command != null) perform(command) else show("Saved $pendingName")
    }

    private fun peopleScreen() {
        val people = store.people
        val names = people.keys.toList()
        AlertDialog.Builder(this).setTitle(if (names.isEmpty()) "No people saved yet" else "Tap a name to remove it")
            .setItems(names.map { "$it  ·  ${people[it]}" }.toTypedArray()) { _, i ->
                confirmRemove(names[i]) { store.people = store.people - names[i] }
            }
            .setPositiveButton("Add person") { _, _ ->
                ask("What do you call them?", "Mummy") {
                    pendingName = Parser.clean(it)
                    pickContact(PICK_TO_SAVE)
                }
            }
            .setNegativeButton("Close", null).show()
    }

    private fun shortcutsScreen() {
        val shortcuts = store.shortcuts
        val phrases = shortcuts.keys.toList()
        AlertDialog.Builder(this).setTitle(if (phrases.isEmpty()) "No shortcuts yet" else "Tap a shortcut to remove it")
            .setItems(phrases.map { "“$it”  →  ${shortcuts[it]}" }.toTypedArray()) { _, i ->
                confirmRemove(phrases[i]) { store.shortcuts = store.shortcuts - phrases[i] }
            }
            .setPositiveButton("Add shortcut") { _, _ ->
                ask("When I say…", "study time") { phrase ->
                    ask("Do this", "set volume to 0 and open drive") { action ->
                        store.shortcuts = store.shortcuts + (Parser.clean(phrase) to action)
                        show("Saved. Say “${Parser.clean(phrase)}” to use it.")
                    }
                }
            }
            .setNegativeButton("Close", null).show()
    }

    private fun confirmRemove(name: String, remove: () -> Unit) {
        AlertDialog.Builder(this).setMessage("Remove “$name”?")
            .setPositiveButton("Remove") { _, _ -> remove() }.setNegativeButton("Keep", null).show()
    }

    private fun ask(title: String, example: String, done: (String) -> Unit) {
        val input = EditText(this).apply { hint = example; setSingleLine() }
        val box = LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
        AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("Save") { _, _ -> input.text.toString().trim().takeIf { it.isNotEmpty() }?.let(done) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun openMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        listOf("My people", "My shortcuts", "Make default assistant", "Privacy", "What can I say?").forEachIndexed { i, s -> menu.menu.add(0, i, i, s) }
        menu.setOnMenuItemClickListener {
            when (it.itemId) {
                0 -> peopleScreen()
                1 -> shortcutsScreen()
                2 -> try {
                    startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
                } catch (e: Exception) {
                    show("Open Settings, Apps, Default apps, Digital assistant, and choose Hukum.")
                }
                3 -> AlertDialog.Builder(this).setTitle("Privacy").setMessage(
                    "Voice: the mic is on only while you see “Listening…”. Your phone's speech service (usually Google) turns it into text. Hukum keeps no recordings.\n\n" +
                        "People and shortcuts: saved only on this phone. Hukum sees only the contacts you pick.\n\n" +
                        "Hukum has no ads, no tracking and no server. Your words are passed to another app only to do what you asked, such as a search.\n\n" +
                        "Uninstalling Hukum deletes everything it saved."
                ).setPositiveButton("Close", null).show()
                4 -> { clearQuestion(); reply.text = ""; examples.visibility = View.VISIBLE }
            }
            true
        }
        menu.show()
    }

    // ---- screen ---------------------------------------------------------------------------------------

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); setCornerRadius(dp(radius).toFloat()) }

    private fun button(text: String, back: Int, front: Int, action: () -> Unit) = label(text, 16f, front, true).apply {
        background = rounded(back, 24)
        gravity = Gravity.CENTER
        minHeight = dp(48)
        minWidth = dp(104)
        setPadding(dp(20), 0, dp(20), 0)
        setOnClickListener { action() }
    }

    @Suppress("DEPRECATION")
    private fun buildScreen(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.setOnApplyWindowInsetsListener { v, insets ->
            v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            insets
        }

        val top = LinearLayout(this).apply { setGravity(Gravity.CENTER_VERTICAL); setPadding(dp(24), dp(12), dp(12), dp(4)) }
        top.addView(label("Hukum", 20f, TEXT, true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        top.addView(label("Menu", 16f, MARIGOLD, true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener { openMenu(it) }
        })
        root.addView(top)

        val middle = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(16), dp(24), dp(16)) }
        heard = label("Tap the mic and speak", 28f, TEXT, true)
        reply = label("", 18f, SOFT).apply { setPadding(0, dp(12), 0, 0); accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        middle.addView(heard)
        middle.addView(reply)

        val answers = LinearLayout(this).apply { setPadding(0, dp(20), 0, 0); visibility = View.GONE }
        answers.addView(button("Yes", MARIGOLD, INK) {
            val action = onYes
            tts?.stop()
            stopListening()
            clearQuestion()
            if (action != null) finish(action())
        })
        answers.addView(button("No", PANEL, TEXT) {
            stopListening()
            clearQuestion()
            show("Okay, cancelled")
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
        yesNo = answers
        middle.addView(answers)

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(12), 0, 0) }
        listOf(
            "Open my Drive", "Call Mummy", "WhatsApp Rahul saying I will be late", "Play Arijit Singh songs",
            "Subah 6 baje ka alarm lagao", "Search my resume in Drive", "Torch jalao", "Take me to Chennai Central",
            "Turn off the torch and open YouTube"
        ).forEach { example ->
            list.addView(label(example, 17f, SOFT).apply {
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(48)
                setOnClickListener { handle(example) }
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        examples = list
        middle.addView(list)
        root.addView(ScrollView(this).apply { addView(middle) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        mic = MicView(this).apply { setOnClickListener { if (listening) stopListening() else listen() } }
        root.addView(mic, LinearLayout.LayoutParams(dp(152), dp(152)).apply { gravity = Gravity.CENTER_HORIZONTAL })

        val typed = EditText(this).apply {
            hint = "Or type a command"
            setHintTextColor(SOFT)
            setTextColor(TEXT)
            textSize = 16f
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_GO
            background = rounded(PANEL, 26)
            minHeight = dp(52)
            setPadding(dp(20), 0, dp(20), 0)
        }
        typed.setOnEditorActionListener { v, _, _ ->
            val text = v.text.toString().trim()
            if (text.isNotEmpty()) {
                stopListening()
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
                v.text = ""
                handle(text)
            }
            true
        }
        root.addView(typed, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(20), dp(8), dp(20), dp(16)) })
        return root
    }
}
