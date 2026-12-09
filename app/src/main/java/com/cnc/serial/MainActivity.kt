package com.cnc.serial

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.webkit.PermissionRequest
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import java.io.File
import java.io.OutputStream
import android.os.Bundle
import android.util.Base64
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private lateinit var web: WebView
    private var port: UsbSerialPort? = null
    private var io: SerialInputOutputManager? = null
    private var chooser: ValueCallback<Array<Uri>>? = null
    private var pending: Pair<UsbDevice, Int>? = null
    private var saveOut: OutputStream? = null
    private var saveWhere = ""
    private val actionPerm = "com.cnc.serial.USB_PERMISSION"
    private val usb by lazy { getSystemService(Context.USB_SERVICE) as UsbManager }

    private var camReq: PermissionRequest? = null
    private val camPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        camReq?.let { if (ok) it.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) else it.deny() }
        camReq = null
    }

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        chooser?.onReceiveValue(uri?.let { arrayOf(it) })
        chooser = null
    }

    private val rcv = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val p = pending
            pending = null
            if (p != null && i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                Thread { doOpen(p.first, p.second) }.start()
            } else js("__ser.opened(false,'ไม่ได้รับอนุญาตใช้ USB')")
        }
    }

    private fun js(code: String) = runOnUiThread { web.evaluateJavascript("window.$code", null) }

    private fun doOpen(d: UsbDevice, baud: Int) {
        try {
            val drv = UsbSerialProber.getDefaultProber().probeDevice(d) ?: throw Exception("ไม่รองรับชิป USB นี้")
            val conn = usb.openDevice(d) ?: throw Exception("เปิดอุปกรณ์ไม่ได้")
            val p = drv.ports[0]
            p.open(conn)
            p.setParameters(baud, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            port = p
            val m = SerialInputOutputManager(p, object : SerialInputOutputManager.Listener {
                override fun onNewData(data: ByteArray) {
                    js("__ser.rx('" + Base64.encodeToString(data, Base64.NO_WRAP) + "')")
                }
                override fun onRunError(e: Exception) {
                    js("__ser.err(" + JSONObject.quote(e.message) + ")")
                }
            })
            io = m
            m.start()
            js("__ser.opened(true,'')")
        } catch (e: Exception) {
            js("__ser.opened(false," + JSONObject.quote(e.message) + ")")
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun list(): String {
            val a = JSONArray()
            for (d in usb.deviceList.values) {
                val n = try { d.productName } catch (e: Exception) { null } ?: d.deviceName
                a.put(JSONObject().put("id", d.deviceId).put("vid", d.vendorId).put("pid", d.productId).put("name", n))
            }
            return a.toString()
        }

        @JavascriptInterface
        fun open(id: Int, baud: Int) {
            val d = usb.deviceList.values.firstOrNull { it.deviceId == id }
            if (d == null) { js("__ser.opened(false,'ไม่พบอุปกรณ์')"); return }
            if (usb.hasPermission(d)) doOpen(d, baud) else {
                pending = Pair(d, baud)
                val pi = PendingIntent.getBroadcast(
                    this@MainActivity, 0,
                    Intent(actionPerm).setPackage(packageName), PendingIntent.FLAG_MUTABLE
                )
                usb.requestPermission(d, pi)
            }
        }

        @JavascriptInterface
        fun write(b64: String) {
            try { port?.write(Base64.decode(b64, Base64.DEFAULT), 2000) }
            catch (e: Exception) { js("__ser.err(" + JSONObject.quote(e.message) + ")") }
        }

        @JavascriptInterface
        fun close() = closePort()

        @JavascriptInterface
        fun openUrl(u: String) {
            if (!u.startsWith("http://") && !u.startsWith("https://")) return
            runOnUiThread {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
            }
        }

        // save a file made by the page (DXF / STL / OBJ / GLB / log) into the Downloads folder
        @JavascriptInterface
        fun saveBegin(name: String, mime: String): Boolean {
            return try {
                saveOut?.close()
                val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                if (Build.VERSION.SDK_INT >= 29) {
                    val cv = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safe)
                        put(MediaStore.Downloads.MIME_TYPE, mime)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CncSerial")
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return false
                    saveOut = contentResolver.openOutputStream(uri)
                    saveWhere = "Download/CncSerial/$safe"
                } else {
                    val dir = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "CncSerial").apply { mkdirs() }
                    val f = File(dir, safe)
                    saveOut = f.outputStream()
                    saveWhere = f.absolutePath
                }
                saveOut != null
            } catch (e: Exception) { false }
        }

        @JavascriptInterface
        fun saveChunk(b64: String) { saveOut?.write(Base64.decode(b64, Base64.DEFAULT)) }

        @JavascriptInterface
        fun saveEnd(): String {
            try { saveOut?.flush(); saveOut?.close() } catch (_: Exception) {}
            saveOut = null
            val w = saveWhere
            runOnUiThread { Toast.makeText(this@MainActivity, "บันทึกแล้ว: $w", Toast.LENGTH_LONG).show() }
            return w
        }
    }

    private fun closePort() {
        io?.stop(); io = null
        try { port?.close() } catch (_: Exception) {}
        port = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ContextCompat.registerReceiver(this, rcv, IntentFilter(actionPerm), ContextCompat.RECEIVER_NOT_EXPORTED)
        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.addJavascriptInterface(Bridge(), "Android")
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(w: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                chooser?.onReceiveValue(null)
                chooser = cb
                picker.launch(arrayOf("*/*"))
                return true
            }
            override fun onPermissionRequest(req: PermissionRequest) {
                runOnUiThread {
                    if (req.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) {
                        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
                            req.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                        else { camReq = req; camPerm.launch(Manifest.permission.CAMERA) }
                    } else req.deny()
                }
            }
            override fun onJsConfirm(v: WebView, url: String, msg: String, r: JsResult): Boolean {
                AlertDialog.Builder(this@MainActivity).setMessage(msg)
                    .setPositiveButton("ตกลง") { _, _ -> r.confirm() }
                    .setNegativeButton("ยกเลิก") { _, _ -> r.cancel() }
                    .setOnCancelListener { r.cancel() }.show()
                return true
            }
        }
        // served from an https origin so the phone camera (getUserMedia) is allowed; http camera streams are let through
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(r.url)
        }
        web.settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.loadUrl("https://appassets.androidplatform.net/assets/index.html")
    }

    override fun onDestroy() {
        closePort()
        unregisterReceiver(rcv)
        super.onDestroy()
    }
}
