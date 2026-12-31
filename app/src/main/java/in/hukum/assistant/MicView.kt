package `in`.hukum.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** Round microphone button. The ring grows with the loudness of the voice. */
class MicView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val icon = context.getDrawable(R.drawable.ic_mic)!!.mutate()
    private var shown = 0f

    var level = 0f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }

    var listening = false
        set(value) {
            field = value
            if (!value) level = 0f
            contentDescription = if (value) "Stop listening" else "Speak a command"
            invalidate()
        }

    init {
        contentDescription = "Speak a command"
        isFocusable = true
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val outer = minOf(cx, cy)
        val button = outer * 0.62f
        shown += (level - shown) * 0.25f
        if (listening) {
            paint.color = 0x40FFB703
            canvas.drawCircle(cx, cy, button + (outer - button) * (0.25f + 0.75f * shown), paint)
        }
        paint.color = if (listening) 0xFFF2F7F5.toInt() else 0xFFFFB703.toInt()
        canvas.drawCircle(cx, cy, button, paint)
        val half = (button * 0.5f).toInt()
        icon.setTint(0xFF06303A.toInt())
        icon.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
        icon.draw(canvas)
        if (listening && kotlin.math.abs(level - shown) > 0.01f) postInvalidateOnAnimation()
    }
}
