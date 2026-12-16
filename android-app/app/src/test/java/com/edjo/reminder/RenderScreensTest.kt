package com.edjo.reminder

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Draws the real screens from the app's own code into PNG files on the JVM, using the
 * Android graphics stack (Robolectric native graphics) — no emulator, no mockup.
 * What it draws is exactly the view tree the app builds.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RenderScreensTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        Prefs.setPin(ctx, null)
        // Reduced motion: the robot then draws its resting pose, so the harness does not
        // wait on an animation that never ends.
        android.provider.Settings.Global.putFloat(
            ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f
        )
        Biometrics.overrideForTests = null
    }

    private fun shoot(view: View, name: String) {
        val w = 1080
        val h = 2200
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        view.draw(canvas)
        val dir = File("build/screenshots").apply { mkdirs() }
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("wrote " + File(dir, "$name.png").absolutePath)
    }

    @Test
    fun renderTypedCodeGate() {
        Prefs.setPin(ctx, "4321")
        Biometrics.overrideForTests = false
        val intent = Intent(ctx, PinGateActivity::class.java).apply {
            putExtra("event_id", "render_pin")
            putExtra("action_id", "approve")
            putExtra("action_label", "تأكيد الدفع")
            putExtra("amount_text", "150.00 EGP")
            putExtra("merchant", "متجر تجريبي")
        }
        val activity = Robolectric.buildActivity(PinGateActivity::class.java, intent).setup().get()
        shadowOf(activity.mainLooper).idle()
        shoot(activity.window.decorView, "1-pin-gate")
    }

    @Test
    fun renderFingerprintGate() {
        Prefs.setPin(ctx, "4321")
        Biometrics.overrideForTests = true
        val intent = Intent(ctx, PinGateActivity::class.java).apply {
            putExtra("event_id", "render_bio")
            putExtra("action_id", "approve")
            putExtra("action_label", "تأكيد الدفع")
            putExtra("amount_text", "150.00 EGP")
            putExtra("merchant", "متجر تجريبي")
        }
        val activity = Robolectric.buildActivity(PinGateActivity::class.java, intent).setup().get()
        shadowOf(activity.mainLooper).idle()
        shoot(activity.window.decorView, "2-fingerprint-gate")
    }

    @Test
    fun renderThePaymentNotificationBody() {
        val item = ReminderItem(
            id = "render_notif_1",
            kind = "approval",
            title = "تأكيد دفع • إدجو",
            body = "طلب دفع من إدجو",
            amount = "150.00",
            currency = "EGP",
            merchant = "متجر تجريبي",
            reason = "اشتراك شهري",
            expiresAtMs = System.currentTimeMillis() + 600_000L
        )
        ApprovalNotifier.show(ctx, item)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val posted = shadowOf(nm).allNotifications.first { it.channelId == ApprovalNotifier.CH_PAYMENT }
        val remote = posted.contentView ?: posted.bigContentView
        if (remote == null) {
            println("notification contentView is not built under Robolectric - the notification chrome needs a device")
            return
        }
        val parent = android.widget.FrameLayout(ctx)
        val view = remote.apply(ctx, parent) ?: run {
            println("notification contentView did not inflate under Robolectric")
            return
        }
        shoot(view, "4-notification-body")
    }

    @Test
    fun renderTheAppWithTheChatTab() {
        // a real running download is what puts the task line on screen
        EdjoTasks.resetForTests()
        DownloadStore.save(
            ctx,
            listOf(
                DownloadRecord(
                    id = "dl_render",
                    url = "https://example.invalid/song.mp3",
                    fileName = "اغنية-الصبح.mp3",
                    status = "downloading",
                    bytes = 37,
                    totalBytes = 100,
                    startedAtMs = 1000L
                )
            )
        )
        ChatStore.saveCache(
            ctx,
            listOf(
                ChatMessage("r1", 1000, "user", "whatsapp", "صباح الخير يا إدجو، فكرني بالدوا"),
                ChatMessage("r2", 2000, "edjo", "app", "صباح النور يا ميدو. فاكرك الساعة ٩ بالليل."),
                ChatMessage("r3", 3000, "user", "app", "تمام، ونزّل لي الأغنية"),
                ChatMessage("r4", 4000, "edjo", "app", "أهو نزل على تليفونك في مجلد التنزيلات. تحب أفكرك بحاجة تانية؟"),
                ChatMessage(
                    "r5", 5000, "edjo", "app", "جهزت لك التقرير والفواتير، نزّلهم من هنا:",
                    attachments = listOf(
                        ChatAttachment("att_1", "تقرير-المصاريف.pdf", "application/pdf", 482_000, "https://example.invalid/a.pdf"),
                        ChatAttachment("att_2", "فواتير-ديسمبر.xlsx", "application/vnd.ms-excel", 12_400_000, "https://example.invalid/b.xlsx")
                    )
                )
            )
        )
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        shadowOf(app).grantPermissions(
            android.Manifest.permission.POST_NOTIFICATIONS,
            android.Manifest.permission.RECORD_AUDIO
        )
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        Prefs.setPermissionsGatePassed(ctx, true)
        Prefs.savePairing(ctx, "http://127.0.0.1:9", "test-token", "إدجو")
        val intent = Intent(ctx, MainActivity::class.java).putExtra("tab", "chat")
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).setup().get()
        shadowOf(activity.mainLooper).idle()
        shoot(activity.window.decorView, "5-app-chat-tab")
    }

    @Test
    fun renderTheSettingsTab() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        shadowOf(app).grantPermissions(
            android.Manifest.permission.POST_NOTIFICATIONS,
            android.Manifest.permission.RECORD_AUDIO
        )
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        Prefs.setPermissionsGatePassed(ctx, true)
        Prefs.savePairing(ctx, "http://127.0.0.1:9", "test-token", "إدجو")
        val intent = Intent(ctx, MainActivity::class.java).putExtra("tab", "settings")
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).setup().get()
        shadowOf(activity.mainLooper).idle()
        shoot(activity.window.decorView, "9-settings-tab")
    }

    @Test
    fun renderTheChatWithFiles() {
        EdjoTasks.resetForTests()
        ChatStore.saveCache(
            ctx,
            listOf(
                ChatMessage("f1", 1000, "user", "app", "ابعتلي تقرير الشهر وفواتير ديسمبر"),
                ChatMessage(
                    "f2", 2000, "edjo", "app", "أهو التقرير والفواتير:",
                    attachments = listOf(
                        ChatAttachment("att_1", "تقرير-المصاريف.pdf", "application/pdf", 482_000, "https://example.invalid/a.pdf"),
                        ChatAttachment("att_2", "فواتير-ديسمبر.xlsx", "application/vnd.ms-excel", 12_400_000, "https://example.invalid/b.xlsx"),
                        ChatAttachment("att_3", "صورة-الإيصال.jpg", "image/jpeg", 890_000, "https://example.invalid/c.jpg")
                    )
                )
            )
        )
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        shadowOf(app).grantPermissions(
            android.Manifest.permission.POST_NOTIFICATIONS,
            android.Manifest.permission.RECORD_AUDIO
        )
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        Prefs.setPermissionsGatePassed(ctx, true)
        Prefs.savePairing(ctx, "http://127.0.0.1:9", "test-token", "إدجو")
        val intent = Intent(ctx, MainActivity::class.java).putExtra("tab", "chat")
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).setup().get()
        shadowOf(activity.mainLooper).idle()
        shoot(activity.window.decorView, "10-chat-files")
    }

    @Test
    fun renderTheCallScreenWithEdjosFace() {
        Prefs.savePairing(ctx, "http://127.0.0.1:9", "test-token", "إدجو")
        val intent = Intent(ctx, CallActivity::class.java).apply {
            putExtra("event_id", "render_call")
            putExtra("incoming", true)
            putExtra("reason", "فكرني بالدوا الساعة ٩")
            putExtra("opening_line", "أهلاً يا ميدو")
        }
        val activity = Robolectric.buildActivity(CallActivity::class.java, intent).setup().get()
        shadowOf(activity.mainLooper).idle()
        shoot(activity.window.decorView, "6-call-face")
    }

    @Test
    fun renderTheDownloadsTab() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        shadowOf(app).grantPermissions(
            android.Manifest.permission.POST_NOTIFICATIONS,
            android.Manifest.permission.RECORD_AUDIO
        )
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        Prefs.setPermissionsGatePassed(ctx, true)
        Prefs.savePairing(ctx, "http://127.0.0.1:9", "test-token", "إدجو")
        DownloadStore.save(
            ctx,
            listOf(
                DownloadRecord(
                    id = "dm_1", url = "https://example.com/lecture.mp4", fileName = "محاضرة الفيزياء.mp4",
                    status = "running", bytes = 42_000_000, totalBytes = 120_000_000, attempts = 1,
                    deviceLabel = "model=SM-A125F"
                ),
                DownloadRecord(
                    id = "dm_2", url = "https://example.com/app.apk", fileName = "تطبيق الملاحظات.apk",
                    status = "done", bytes = 18_400_000, totalBytes = 18_400_000,
                    localPath = "file:///storage/emulated/0/Download/app.apk"
                ),
                DownloadRecord(
                    id = "dm_3", url = "https://broken.example/mix.mp3", fileName = "أغنية.mp3",
                    status = "failed", attempts = 3, lastError = "فشل من المصدر (404)"
                ),
                DownloadRecord(
                    id = "dm_4", url = "https://example.com/notes.pdf", fileName = "ملاحظات.pdf",
                    status = "on_computer", target = DownloadTarget.COMPUTER
                )
            )
        )
        val intent = Intent(ctx, MainActivity::class.java).putExtra("tab", "downloads")
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).setup().get()
        shadowOf(activity.mainLooper).idle()
        shoot(activity.window.decorView, "8-downloads-tab")
    }

    @Test
    fun renderProviderKeyScreen() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("edjo://provider?id=groq&name=Groq&event=evt_prov_1"))
        val activity = Robolectric.buildActivity(ProviderKeyActivity::class.java, intent).setup().get()
        shadowOf(activity.mainLooper).idle()
        shoot(activity.window.decorView, "3-provider-key")
    }

    @Test
    fun renderTheHomeTab() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        shadowOf(app).grantPermissions(
            android.Manifest.permission.POST_NOTIFICATIONS,
            android.Manifest.permission.RECORD_AUDIO
        )
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        Prefs.setPermissionsGatePassed(ctx, true)
        Prefs.savePairing(ctx, "http://127.0.0.1:9", "test-token", "إدجو")
        val activity = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java))
            .setup().get()
        shadowOf(activity.mainLooper).idle()
        shoot(activity.window.decorView, "11-home-tab")
    }
}
