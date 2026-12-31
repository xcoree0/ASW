package io.github.asw

import android.app.Activity
import android.content.Context
import android.graphics.*
import android.net.*
import android.os.Bundle
import android.text.InputType
import android.view.*
import android.view.inputmethod.*
import android.widget.*
import java.io.*
import java.nio.*
import java.util.concurrent.Executors
import kotlin.concurrent.thread

class Screen : Activity() {
    private lateinit var view: VncView
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view = VncView(this, "$filesDir/rootfs/tmp/.asw-vnc")
        val keys = Button(this).apply {
            text = "⌨"; alpha = .6f
            setOnClickListener { view.requestFocus(); getSystemService(InputMethodManager::class.java).showSoftInput(view, 0) }
        }
        setContentView(FrameLayout(this).apply {
            addView(view); addView(keys, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        })
    }
    override fun onDestroy() { view.close(); super.onDestroy() }
}

/** Küçük bir RFB (VNC) istemcisi: yalnızca uygulamaya özel Unix soketi, Raw kodlama. */
private class VncView(c: Context, path: String) : View(c) {
    private val socket = LocalSocket()
    private val sender = Executors.newSingleThreadExecutor()
    private var out: OutputStream? = null
    private var bmp: Bitmap? = null
    private val dst = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var right = false

    init {
        isFocusable = true; isFocusableInTouchMode = true
        thread { runCatching { connect(path) }.onFailure { e -> post { Toast.makeText(context, "Ekran: ${e.message}", Toast.LENGTH_LONG).show() } } }
    }

    private fun send(body: DataOutputStream.() -> Unit) = sender.execute {
        val b = ByteArrayOutputStream()
        DataOutputStream(b).body()
        runCatching { out?.write(b.toByteArray()) }
    }

    private fun connect(path: String) {
        socket.connect(LocalSocketAddress(path, LocalSocketAddress.Namespace.FILESYSTEM))
        val i = DataInputStream(socket.inputStream.buffered(65536))
        val o = socket.outputStream
        i.readFully(ByteArray(12)); o.write("RFB 003.008\n".toByteArray())
        i.readFully(ByteArray(i.readUnsignedByte())); o.write(1)
        check(i.readInt() == 0); o.write(1)
        val w = i.readUnsignedShort(); val h = i.readUnsignedShort()
        i.readFully(ByteArray(16)); i.readFully(ByteArray(i.readInt()))
        o.write(byteArrayOf(0, 0, 0, 0, 32, 24, 0, 1, 0, -1, 0, -1, 0, -1, 16, 8, 0, 0, 0, 0))
        o.write(byteArrayOf(2, 0, 0, 1, 0, 0, 0, 0))
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp = b; out = o
        fun request(inc: Int) = send { writeByte(3); writeByte(inc); writeInt(0); writeShort(w); writeShort(h) }
        request(0)
        while (true) when (i.readUnsignedByte()) {
            0 -> {
                i.readByte()
                repeat(i.readUnsignedShort()) {
                    val x = i.readUnsignedShort(); val y = i.readUnsignedShort()
                    val rw = i.readUnsignedShort(); val rh = i.readUnsignedShort()
                    check(i.readInt() == 0)
                    val raw = ByteArray(rw * rh * 4); i.readFully(raw)
                    val px = IntArray(rw * rh)
                    ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(px)
                    for (n in px.indices) px[n] = px[n] or (0xFF shl 24)
                    if (px.isNotEmpty()) b.setPixels(px, 0, rw, x, y, rw, rh)
                }
                postInvalidate(); request(1)
            }
            2 -> Unit
            3 -> { i.readFully(ByteArray(3)); i.readFully(ByteArray(i.readInt())) }
            else -> error("Bilinmeyen VNC iletisi")
        }
    }

    override fun onDraw(canvas: Canvas) {
        val b = bmp ?: return
        val s = minOf(width.toFloat() / b.width, height.toFloat() / b.height)
        dst.set((width - b.width * s) / 2, (height - b.height * s) / 2, (width + b.width * s) / 2, (height + b.height * s) / 2)
        canvas.drawBitmap(b, null, dst, paint)
    }

    private fun pointer(mask: Int, e: MotionEvent) {
        val b = bmp ?: return
        val x = ((e.x - dst.left) * b.width / dst.width()).toInt().coerceIn(0, b.width - 1)
        val y = ((e.y - dst.top) * b.height / dst.height()).toInt().coerceIn(0, b.height - 1)
        send { writeByte(5); writeByte(mask); writeShort(x); writeShort(y) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { right = false; pointer(0, e); pointer(1, e) }
            MotionEvent.ACTION_POINTER_DOWN -> { right = true; pointer(0, e); pointer(4, e); pointer(0, e) }
            MotionEvent.ACTION_MOVE -> if (!right) pointer(1, e)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (!right) pointer(0, e)
        }
        return true
    }

    private fun key(sym: Int, down: Boolean) = send { writeByte(4); writeByte(if (down) 1 else 0); writeShort(0); writeInt(sym) }
    private fun tap(sym: Int) { key(sym, true); key(sym, false) }
    private fun uni(c: Int) = if (c < 256) c else 0x01000000 or c

    private fun keysym(e: KeyEvent) = when (e.keyCode) {
        KeyEvent.KEYCODE_DEL -> 0xff08
        KeyEvent.KEYCODE_TAB -> 0xff09
        KeyEvent.KEYCODE_ENTER -> 0xff0d
        KeyEvent.KEYCODE_ESCAPE -> 0xff1b
        KeyEvent.KEYCODE_FORWARD_DEL -> 0xffff
        KeyEvent.KEYCODE_DPAD_LEFT -> 0xff51
        KeyEvent.KEYCODE_DPAD_UP -> 0xff52
        KeyEvent.KEYCODE_DPAD_RIGHT -> 0xff53
        KeyEvent.KEYCODE_DPAD_DOWN -> 0xff54
        KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> 0xffe1
        KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> 0xffe3
        KeyEvent.KEYCODE_ALT_LEFT -> 0xffe9
        else -> uni(e.getUnicodeChar(e.metaState and (KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_MASK).inv()))
    }

    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        val s = keysym(e); if (s == 0) return super.onKeyDown(code, e)
        key(s, true); return true
    }
    override fun onKeyUp(code: Int, e: KeyEvent): Boolean {
        val s = keysym(e); if (s == 0) return super.onKeyUp(code, e)
        key(s, false); return true
    }

    override fun onCheckIsTextEditor() = true
    override fun onCreateInputConnection(info: EditorInfo): InputConnection {
        info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        info.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence, position: Int): Boolean {
                text.codePoints().forEach { tap(if (it == 10) 0xff0d else uni(it)) }; return true
            }
            override fun deleteSurroundingText(before: Int, after: Int): Boolean { repeat(before) { tap(0xff08) }; return true }
        }
    }

    fun close() { sender.shutdown(); runCatching { socket.shutdownInput() }; socket.close() }
}
