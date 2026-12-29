@file:Suppress("UNCHECKED_CAST")

package tw.nekomimi.nekogram.utils

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.graphics.createBitmap
import androidx.core.view.setPadding
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.NotFoundException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.WriterException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.messenger.TelegramQRCodeWriter
import org.telegram.messenger.Utilities
import org.telegram.messenger.browser.Browser
import tw.nekomimi.nekogram.ui.BottomBuilder
import tw.nekomimi.nekogram.utils.AlertUtil.showToast
import xyz.nextalone.nagram.NaConfig


object ProxyUtil {

    private var networkCallbackRegistered = false

    @JvmStatic
    fun registerNetworkCallback() {
        if (networkCallbackRegistered) return
        val manager = ApplicationLoader.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var lastVpn: Boolean? = null

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                if (!NaConfig.disableProxyWhenVpnEnabled.Bool()) {
                    lastVpn = null
                    return
                }
                val vpn = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                if (vpn == lastVpn) return
                lastVpn = vpn
                val enabled = SharedConfig.isProxyEnabled()
                if (!vpn && SharedConfig.currentProxy == null) {
                    SharedConfig.proxyList.firstOrNull { it.settings.isValid }?.let { SharedConfig.setCurrentProxy(it) }
                } else if (enabled == vpn) {
                    SharedConfig.setProxyEnable(!vpn)
                }
            }
        }
        try {
            // Read and update the same list as the proxy screen on its UI thread.
            manager.registerDefaultNetworkCallback(callback, ApplicationLoader.applicationHandler)
            networkCallbackRegistered = true
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    @JvmStatic
    fun getOwnerActivity(ctx: Context): Activity {

        if (ctx is Activity) return ctx

        if (ctx is ContextWrapper) return getOwnerActivity(ctx.baseContext)

        error("unable cast ${ctx.javaClass.name} to activity")

    }

    @JvmStatic
    @JvmOverloads
    fun showQrDialog(ctx: Context, text: String, icon: ((Int) -> Bitmap)? = null): AlertDialog {

        val code = createQRCode(text, icon = icon)

        ctx.setTheme(R.style.Theme_TMessages)

        return AlertDialog.Builder(ctx).setView(LinearLayout(ctx).apply {

            gravity = Gravity.CENTER
            setBackgroundColor(Color.TRANSPARENT)

            addView(LinearLayout(ctx).apply {
                val root = this

                gravity = Gravity.CENTER
                setBackgroundColor(Color.WHITE)
                setPadding(AndroidUtilities.dp(16f))

                val width = AndroidUtilities.dp(260f)

                addView(ImageView(ctx).apply {

                    setImageBitmap(code)

                    scaleType = ImageView.ScaleType.FIT_XY

                    setOnLongClickListener {

                        val builder = BottomBuilder(ctx)

                        builder.addItems(arrayOf(

                                getString(R.string.SaveToGallery),
                                getString(R.string.Cancel)

                        ), intArrayOf(

                                R.drawable.msg_gallery,
                                R.drawable.msg_cancel

                        )) { i, _, _ ->

                            if (i == 0) saveQrCode(root)

                        }

                        builder.show()

                        return@setOnLongClickListener true

                    }

                }, LinearLayout.LayoutParams(width, width))

            }, LinearLayout.LayoutParams(-2, -2).apply {

                gravity = Gravity.CENTER

            })

        }).create().apply {

            show()
            window?.setBackgroundDrawableResource(android.R.color.transparent)

        }

    }

    private fun saveQrCode(root: View) {
        val ctx = root.context
        if (Build.VERSION.SDK_INT < 29 && ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            AndroidUtilities.findActivity(ctx)?.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 4)
            return
        }
        val snapshot = runCatching { loadBitmapFromView(root) }.getOrElse {
            FileLog.e(it)
            showToast(getString(R.string.ErrorOccurred))
            return
        }
        Utilities.globalQueue.postRunnable {
            val saved = try {
                MediaController.savePngToGallery(snapshot)
            } catch (e: Exception) {
                FileLog.e(e)
                false
            } finally {
                snapshot.recycle()
            }
            AndroidUtilities.runOnUIThread {
                showToast(getString(if (saved) R.string.PhotoSavedHint else R.string.ErrorOccurred))
            }
        }
    }

    private fun loadBitmapFromView(v: View): Bitmap {
        val b = createBitmap(v.width, v.height)
        val c = Canvas(b)
        v.draw(c)
        return b
    }

    @JvmStatic
    fun createQRCode(text: String, size: Int = 768, icon: ((Int) -> Bitmap)? = null): Bitmap {
        return try {
            val hints = HashMap<EncodeHintType, Any>()
            hints[EncodeHintType.ERROR_CORRECTION] = ErrorCorrectionLevel.M
            TelegramQRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints, null, null, icon)
        } catch (e: WriterException) {
            FileLog.e(e)
            createBitmap(size, size)
        }
    }

    val qrReader = QRCodeReader()

    @JvmStatic
    fun tryReadQR(ctx: Activity, bitmap: Bitmap) {

        val intArray = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(intArray, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, intArray)

        try {

            val result = try {
                qrReader.decode(BinaryBitmap(GlobalHistogramBinarizer(source)), mapOf(
                        DecodeHintType.TRY_HARDER to true
                ))
            } catch (_: NotFoundException) {
                qrReader.decode(BinaryBitmap(GlobalHistogramBinarizer(source.invert())), mapOf(
                        DecodeHintType.TRY_HARDER to true
                ))
            }

            showLinkAlert(ctx, result.text)

        } catch (_: Throwable) {

            showToast(getString(R.string.NoQrFound))

        }

    }

    @JvmStatic
    @JvmOverloads
    fun showLinkAlert(ctx: Activity, text: String, tryInternal: Boolean = true) {

        val builder = BottomBuilder(ctx)

        if (tryInternal) {
            runCatching {
                if (Browser.isInternalUrl(text, booleanArrayOf(false))) {
                    Browser.openUrl(ctx, text)
                    return
                }
            }
        }

        builder.addTitle(text)

        builder.addItems(arrayOf(
                getString(R.string.Open),
                getString(R.string.Copy),
                getString(R.string.ShareQRCode)
        ), intArrayOf(
                R.drawable.web_browser,
                R.drawable.msg_copy,
                R.drawable.msg_qrcode
        )) { which, _, _ ->
            when (which) {
                0 -> Browser.openUrl(ctx, text)
                1 -> {
                    AndroidUtilities.addToClipboard(text)
                    showToast(getString(R.string.LinkCopied))
                }
                else -> showQrDialog(ctx, text)
            }
        }

        builder.show()

    }

    @JvmStatic
    fun importFromClipboard(ctx: Activity) {

        val text = (ApplicationLoader.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.text?.toString()

        val proxies = mutableListOf<SharedConfig.ProxyInfo>()

        var error = false

        text?.trim()?.split('\n')?.map { it.split(" ") }?.forEach { it ->

            it.forEach { line ->

                if (line.startsWith("tg://proxy") ||
                    line.startsWith("tg://socks") ||
                    line.startsWith("https://t.me/proxy") ||
                    line.startsWith("https://t.me/socks")) {

                    runCatching { proxies.add(SharedConfig.ProxyInfo.fromUrl(line)) }.onFailure {

                        error = true

                        showToast(getString(R.string.BrokenLink) + ": ${it.message ?: it.javaClass.simpleName}")

                    }

                }

            }

        }

        runCatching {

            if (proxies.isEmpty() && !error) {

                String(Base64.decode(text, Base64.NO_PADDING)).trim().split('\n').map { it.split(" ") }.forEach { str ->

                    str.forEach { line ->

                        if (line.startsWith("tg://proxy") ||
                            line.startsWith("tg://socks") ||
                            line.startsWith("https://t.me/proxy") ||
                            line.startsWith("https://t.me/socks")) {

                            runCatching { proxies.add(SharedConfig.ProxyInfo.fromUrl(line)) }.onFailure {

                                error = true

                                showToast(getString(R.string.BrokenLink) + ": ${it.message ?: it.javaClass.simpleName}")

                            }

                        }

                    }

                }

            }

        }

        if (proxies.isEmpty()) {

            if (!error) showToast(getString(R.string.BrokenLink))

            return

        } else if (!error) {

            AlertUtil.showSimpleAlert(ctx, getString(R.string.ImportedProxies) + "\n\n" + proxies.joinToString("\n") { it.settings.address })

        }

        proxies.forEach {

            SharedConfig.addProxy(it)

        }

        AndroidUtilities.runOnUIThread {

            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged)

        }

    }

}
