package com.aneb.probe.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

/** True launcher route, no fixture, no third-party click. Requires an already disconnected disposable emulator. */
class DouyinFixedEntryOfflineInstrumentation {
    @Test fun officialPanelReplacesOnlyDouyinRing() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val ctx = ins.targetContext
        val pkg = ctx.packageName
        check(pkg == "com.aneb.probe.codex" && Build.HARDWARE in setOf("ranchu","goldfish")) {
            "Only the disposable Android emulator and debug package are eligible; no phone."
        }
        val args = InstrumentationRegistry.getArguments()
        val label = args.getString("entryRun").orEmpty()
        require(label.matches(Regex("[a-z0-9-]{4,48}"))) { "Supply a unique -e entryRun label" }
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val internetObserved = AtomicBoolean(false)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { internetObserved.set(true) }
        }
        @Suppress("DEPRECATION")
        fun offline() {
            check(!internetObserved.get() && cm.activeNetwork == null && cm.allNetworks.none {
                cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            }) { "An active route is present; refusing to open any ANEB screen." }
        }
        offline()
        val out=File(ctx.filesDir, "douyin-fixed-entry-offline-$label")
        check(out.mkdir()) { "Will not overwrite run artifacts" }
        cm.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),cb)
        try {
            offline()
            val device=UiDevice.getInstance(ins)
            val intent=ctx.packageManager.getLaunchIntentForPackage(pkg) ?: error("No ordinary launcher entry")
            check(intent.component?.className==MainActivity::class.java.name) { "Unexpected launcher activity" }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                fun seen(s:String) {
                    assertTrue("Missing visible target: $s",device.wait(Until.hasObject(By.text(s).pkg(pkg)),8_000))
                }
                fun absent(s:String) {
                    assertTrue("Unexpected control: $s",device.wait(Until.gone(By.text(s).pkg(pkg)),2_000))
                }
                fun tap(s:String) {
                    offline();seen(s);assertEquals(pkg,device.currentPackageName)
                    val node=device.findObject(By.text(s).pkg(pkg)) ?: error("Selection moved: $s")
                    check(node.isEnabled && !node.visibleBounds.isEmpty)
                    node.click()
                }
                fun capture(tag:String) {
                    offline();assertEquals(pkg,device.currentPackageName)
                    val done=CountDownLatch(1); val result=AtomicInteger(-1)
                    lateinit var image:Bitmap
                    scenario.onActivity { a ->
                        check(a.hasWindowFocus())
                        val v=a.findViewById<View>(android.R.id.content);val r=Rect()
                        check(v.getLocalVisibleRect(r) && !r.isEmpty)
                        val origin=IntArray(2);v.getLocationInWindow(origin);r.offset(origin[0],origin[1])
                        val w=minOf(r.width(),720); val h=(r.height().toLong()*w/r.width()).toInt().coerceAtLeast(1)
                        image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
                        PixelCopy.request(a.window,r,image,{ rc->result.set(rc);done.countDown() }, Handler(Looper.getMainLooper()))
                    }
                    assertTrue("No owned-window PixelCopy callback",done.await(5,TimeUnit.SECONDS))
                    try {
                        assertEquals(PixelCopy.SUCCESS,result.get())
                        File(out,"$tag.png").outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
                    } finally { image.recycle() }
                }
                // The app is not preselected on cold start and must not route by tapping an ANEB GO.
                seen("选择一个应用");seen("GO");seen("抖音")
                capture("01-home")
                // Selection stays local; only GO opens the panel. Never touch the official playback button.
                tap("抖音");seen("GO");seen("网络诊断");absent("返回首页")
                tap("GO");seen("抖音 · 固定作品");absent("GO")
                assertFalse("Old manual workflow visible",device.hasObject(By.pkg(pkg).textContains("按录屏复核")))
                capture("02-official-offline")
                // The official view owns its full width. Category and bottom tab navigation stay on home.
                absent("AI 应用");absent("网络诊断")
                tap("返回首页");seen("选择一个应用");seen("GO");absent("抖音 · 固定作品")
                tap("AI 应用");seen("DeepSeek");seen("未接入")
                capture("03-other-category")
                tap("短视频");seen("选择一个应用");seen("GO");absent("抖音 · 固定作品")
                // Separate local-only gesture checks the Back path without issuing any official playback request.
                tap("抖音");seen("GO");tap("GO");seen("抖音 · 固定作品");offline()
                assertEquals(pkg,device.currentPackageName);device.pressBack()
                seen("选择一个应用");seen("GO");absent("抖音 · 固定作品")
                capture("04-after-back")
                offline()
                File(out,"scope.txt").writeText("production launcher UI on disconnected emulator; no official player tap; no playback or network performance claim\n")
            }
            offline()
        } finally { cm.unregisterNetworkCallback(cb) }
    }
}
