package com.example.gbapad

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.*
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*

@SuppressLint("MissingPermission", "ClickableViewAccessibility")
class MainActivity : Activity() {

    private var hid: BluetoothHidDevice? = null
    private var host: BluetoothDevice? = null
    private var buttons = 0
    private var dpad = 0
    private lateinit var status: TextView

    // ปุ่ม 16 ปุ่ม + Hat switch (ลูกศร) เรียงตามมาตรฐาน Android
    private val descriptor = byteArrayOf(
        0x05, 0x01, 0x09, 0x05, 0xA1.toByte(), 0x01,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x15, 0x00, 0x25, 0x01,
        0x75, 0x01, 0x95.toByte(), 0x10, 0x81.toByte(), 0x02,
        0x05, 0x01, 0x09, 0x39, 0x15, 0x00, 0x25, 0x07,
        0x35, 0x00, 0x46, 0x3B, 0x01, 0x65, 0x14,
        0x75, 0x04, 0x95.toByte(), 0x01, 0x81.toByte(), 0x42,
        0x75, 0x04, 0x95.toByte(), 0x01, 0x81.toByte(), 0x03,
        0xC0.toByte()
    )

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        if (Build.VERSION.SDK_INT >= 31) {
            requestPermissions(arrayOf(
                "android.permission.BLUETOOTH_CONNECT",
                "android.permission.BLUETOOTH_ADVERTISE"), 1)
        }
        buildUi()
        val adapter = getSystemService(BluetoothManager::class.java).adapter
        adapter.getProfileProxy(this, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                hid = proxy as BluetoothHidDevice
                val sdp = BluetoothHidDeviceAppSdpSettings(
                    "GBA Pad", "Phone gamepad", "DIY",
                    BluetoothHidDevice.SUBCLASS1_COMBO, descriptor)
                hid!!.registerApp(sdp, null, null, mainExecutor, object : BluetoothHidDevice.Callback() {
                    override fun onConnectionStateChanged(d: BluetoothDevice, s: Int) {
                        host = if (s == BluetoothProfile.STATE_CONNECTED) d else null
                        status.text = if (host != null) "เชื่อมต่อแล้ว: ${d.name}" else "ยังไม่เชื่อมต่อ"
                    }
                })
            }
            override fun onServiceDisconnected(p: Int) { hid = null }
        }, BluetoothProfile.HID_DEVICE)
    }

    private fun send() {
        val h = host ?: return
        val hat = when (dpad) {
            1 -> 0; 3 -> 1; 2 -> 2; 6 -> 3; 4 -> 4; 12 -> 5; 8 -> 6; 9 -> 7
            else -> 8
        }
        hid?.sendReport(h, 0, byteArrayOf(
            (buttons and 0xFF).toByte(),
            ((buttons shr 8) and 0xFF).toByte(),
            hat.toByte()))
    }

    private fun btn(label: String, size: Int = 64, onChange: (Boolean) -> Unit): Button =
        Button(this).apply {
            text = label
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { setMargins(4, 4, 4, 4) }
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { v.isPressed = true; onChange(true); send() }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.isPressed = false; onChange(false); send() }
                }
                true
            }
        }

    // bit = ลำดับปุ่มมาตรฐาน Android: A=0 B=1 X=3 Y=4 L1=6 R1=7 Select=10 Start=11
    private fun face(label: String, bit: Int, size: Int = 64) = btn(label, size) { on ->
        buttons = if (on) buttons or (1 shl bit) else buttons and (1 shl bit).inv()
    }
    private fun dir(label: String, bit: Int) = btn(label) { on ->
        dpad = if (on) dpad or (1 shl bit) else dpad and (1 shl bit).inv()
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun row(vararg v: View) = LinearLayout(this).apply {
        gravity = Gravity.CENTER; v.forEach { addView(it) }
    }
    private fun spacer() = View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(64), dp(64)) }

    private fun buildUi() {
        status = TextView(this).apply { text = "ยังไม่เชื่อมต่อ"; gravity = Gravity.CENTER }
        val connect = Button(this).apply { text = "เชื่อมต่อ"; setOnClickListener { pickHost() } }

        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(row(spacer(), dir("▲", 0), spacer()))
            addView(row(dir("◀", 3), spacer(), dir("▶", 1)))
            addView(row(spacer(), dir("▼", 2), spacer()))
        }
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(row(face("X", 3)))
            addView(row(face("Y", 4), spacer(), face("A", 0)))
            addView(row(face("B", 1)))
        }
        val mid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            addView(row(face("L", 6), face("R", 7)))
            addView(row(face("Select", 10, 56), face("Start", 11, 56)))
            addView(status); addView(connect)
        }
        setContentView(LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(left); addView(mid); addView(right)
        })
    }

    private fun pickHost() {
        startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
            .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120))
        val adapter = getSystemService(BluetoothManager::class.java).adapter
        val list = adapter.bondedDevices.toList()
        AlertDialog.Builder(this).setTitle("เลือกเครื่องเกม")
            .setItems(list.map { it.name ?: it.address }.toTypedArray()) { _, i ->
                hid?.connect(list[i])
            }.show()
    }
}
